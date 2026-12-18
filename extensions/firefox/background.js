const ext = globalThis.browser ?? globalThis.chrome;
const HOST_NAME = "com.mmsuo.intranetpass";

const HOST_NOT_FOUND_MSG =
  "未找到本机宿主。请打开桌面应用 → 扩展 → 注册，然后重启浏览器。";
const APP_UNAVAILABLE_MSG =
  "桌面应用未运行或已从托盘退出。请从托盘打开或重新启动。";
const VAULT_LOCKED_MSG = "保险库已锁定。请先在桌面应用中解锁，再选择账号。";

function nextId() {
  return `ext-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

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

async function lookupForHost(host) {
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
    return { ok: false, message: VAULT_LOCKED_MSG };
  }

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
    return { ok: false, message: VAULT_LOCKED_MSG };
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

ext.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  if (!message || message.type !== "ipass.lookup") {
    return false;
  }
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
});
