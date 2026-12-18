/**
 * Service worker：扩展 ↔ Native Messaging 宿主的 RPC 门面。
 * content-inline / popup 发 `ipass.*` 消息到此；本文件再 sendNativeMessage 到桌面应用。
 * Chromium / Firefox 共用同一逻辑（两边源文件保持同步）。
 */
const ext = globalThis.browser ?? globalThis.chrome;
const HOST_NAME = "com.mmsuo.intranetpass";

const HOST_NOT_FOUND_MSG =
  "未找到本机宿主。请打开桌面应用 → 完整设置 → 浏览器 → 注册，然后重启浏览器。";
const APP_UNAVAILABLE_MSG =
  "桌面应用未运行或已从托盘退出。请从托盘打开或重新启动。";
const VAULT_LOCKED_MSG = "保险库已锁定。请先在桌面应用中解锁，再选择账号。";

function nextId() {
  return `ext-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

/** 把浏览器原始 NM 英文错误映射成可操作的中文引导（宿主未注册 / 应用未运行）。 */
function mapNativeError(rawMessage) {
  const text = (rawMessage || "").toString();
  const lower = text.toLowerCase();
  if (
    lower.includes("specified native messaging host") ||
    (lower.includes("native messaging host") && lower.includes("not found")) ||
    lower.includes("host not found") ||
    (lower.includes("找不到") && lower.includes("host")) ||
    (lower.includes("access denied") && lower.includes("native"))
  ) {
    return HOST_NOT_FOUND_MSG;
  }
  if (
    lower.includes("app_unavailable") ||
    lower.includes("desktop app is not running") ||
    lower.includes("loopback is unreachable") ||
    lower.includes("桌面应用未运行")
  ) {
    return APP_UNAVAILABLE_MSG;
  }
  if (!text.trim()) {
    return HOST_NOT_FOUND_MSG;
  }
  if (/native messaging/i.test(text) && /host/i.test(text)) {
    return HOST_NOT_FOUND_MSG;
  }
  return text;
}

/**
 * 单次 Native Messaging RPC。失败统一带 nativeUnavailable，供上层展示安装引导而非裸英文。
 * @param {string} type BridgeProtocol 请求 type（如 lookupCredentials）
 * @param {object} [extra] 其余字段（host / id / username …）
 */
async function rpc(type, extra) {
  const request = { type, requestId: nextId(), ...(extra || {}) };
  let response;
  try {
    response = await ext.runtime.sendNativeMessage(HOST_NAME, request);
  } catch (error) {
    const failure = new Error(mapNativeError(error && error.message));
    failure.nativeUnavailable = true;
    throw failure;
  }
  if (ext.runtime.lastError) {
    const failure = new Error(mapNativeError(ext.runtime.lastError.message));
    failure.nativeUnavailable = true;
    throw failure;
  }
  if (!response) {
    const failure = new Error(HOST_NOT_FOUND_MSG);
    failure.nativeUnavailable = true;
    throw failure;
  }
  return response;
}

/** 先 getStatus：应用未跑 / 库锁定则短路，避免 lookup 泄露半截错误。 */
async function ensureUnlocked() {
  let status;
  try {
    status = await rpc("getStatus");
  } catch (error) {
    return {
      ok: false,
      message: error && error.message ? error.message : HOST_NOT_FOUND_MSG,
    };
  }

  if (status.appRunning === false || status.code === "APP_UNAVAILABLE") {
    return {
      ok: false,
      message:
        status.message && /[\u4e00-\u9fff]/.test(status.message)
          ? status.message
          : APP_UNAVAILABLE_MSG,
    };
  }
  if (status.unlocked !== true) {
    return { ok: false, code: "LOCKED", message: VAULT_LOCKED_MSG };
  }
  return { ok: true };
}

async function lookupForHost(host) {
  const gate = await ensureUnlocked();
  if (!gate.ok) return gate;

  let lookup;
  try {
    lookup = await rpc("lookupCredentials", { host });
  } catch (error) {
    return {
      ok: false,
      message: error && error.message ? mapNativeError(error.message) : "凭据查询失败。",
    };
  }

  if (lookup.code === "APP_UNAVAILABLE" || lookup.appRunning === false) {
    return { ok: false, message: APP_UNAVAILABLE_MSG };
  }
  if (lookup.type === "error" && lookup.code === "LOCKED") {
    return { ok: false, code: "LOCKED", message: VAULT_LOCKED_MSG };
  }
  if (lookup.allowed === false) {
    return {
      ok: false,
      message: `当前站点 ${host} 无法识别为有效 host，未填充。`,
    };
  }

  return {
    ok: true,
    host,
    normalizedHost: lookup.normalizedHost || host,
    credentials: Array.isArray(lookup.credentials) ? lookup.credentials : [],
  };
}

function mapMutationFailure(response) {
  if (!response) {
    return { ok: false, message: HOST_NOT_FOUND_MSG };
  }
  if (response.code === "LOCKED" || response.unlocked === false) {
    return { ok: false, code: "LOCKED", message: VAULT_LOCKED_MSG };
  }
  if (response.code === "APP_UNAVAILABLE" || response.appRunning === false) {
    return { ok: false, message: APP_UNAVAILABLE_MSG };
  }
  if (response.code === "INVALID_HOST") {
    return {
      ok: false,
      code: "INVALID_HOST",
      message: "站点无效。请填写可规范化的 host（可粘贴完整登录 URL）。",
    };
  }
  if (response.code === "NOT_FOUND") {
    return { ok: false, code: "NOT_FOUND", message: "找不到该凭据，可能已被删除。" };
  }
  if (response.message && /[\u4e00-\u9fff]/.test(response.message)) {
    return { ok: false, code: response.code || undefined, message: response.message };
  }
  if (response.code === "INVALID_REQUEST") {
    return { ok: false, code: "INVALID_REQUEST", message: "请填写用户名和密码。" };
  }
  return {
    ok: false,
    code: response.code || undefined,
    message: response.message ? mapNativeError(response.message) : "操作失败。",
  };
}

/**
 * 增删改入口：同样先 ensureUnlocked，再转发桌面 RPC。
 * @param {"addCredential"|"updateCredential"|"deleteCredential"} rpcType
 */
async function mutateCredential(rpcType, payload) {
  const gate = await ensureUnlocked();
  if (!gate.ok) return gate;

  let response;
  try {
    response = await rpc(rpcType, payload || {});
  } catch (error) {
    return {
      ok: false,
      message: error && error.message ? mapNativeError(error.message) : "操作失败。",
    };
  }

  if (response.type === "error" || response.ok === false) {
    return mapMutationFailure(response);
  }

  return {
    ok: true,
    type: response.type,
    credential: response.credential || null,
    credentials: Array.isArray(response.credentials) ? response.credentials : undefined,
    normalizedHost: response.normalizedHost || null,
  };
}

/**
 * 内容脚本 / popup 消息总线。
 * 返回 true = 异步 sendResponse（MV3 必须），否则监听器会提前结束。
 */
ext.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  if (!message || typeof message.type !== "string") {
    return false;
  }

  if (message.type === "ipass.lookup") {
    const host = typeof message.host === "string" ? message.host : "";
    if (!host) {
      sendResponse({ ok: false, message: "缺少站点 host。" });
      return false;
    }
    lookupForHost(host)
      .then((result) => sendResponse(result))
      .catch((error) => {
        sendResponse({
          ok: false,
          message: error && error.message ? error.message : HOST_NOT_FOUND_MSG,
        });
      });
    return true;
  }

  if (
    message.type === "ipass.addCredential" ||
    message.type === "ipass.updateCredential" ||
    message.type === "ipass.deleteCredential"
  ) {
    const rpcType = message.type.replace(/^ipass\./, "");
    const payload = {};
    if (typeof message.id === "string") payload.id = message.id;
    if (typeof message.host === "string") payload.host = message.host;
    if (typeof message.title === "string") payload.title = message.title;
    if (typeof message.username === "string") payload.username = message.username;
    if (typeof message.password === "string") payload.password = message.password;
    mutateCredential(rpcType, payload)
      .then((result) => sendResponse(result))
      .catch((error) => {
        sendResponse({
          ok: false,
          message: error && error.message ? error.message : HOST_NOT_FOUND_MSG,
        });
      });
    return true;
  }

  return false;
});
