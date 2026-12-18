/**
 * Service worker：扩展 ↔ 桌面应用 RPC 门面。
 *
 * 延迟策略（避免每次填充冷启动完整 JVM）：
 * 1. 优先用缓存的 loopback HTTP（首次 NM getStatus/ping 带回 pairing）；
 * 2. 否则用 connectNative 长连接（同一宿主进程处理多条消息）；
 * 3. popup / content 一律经本 SW，不再各自 sendNativeMessage。
 *
 * Chromium / Firefox 共用同一逻辑（两边源文件保持同步）。
 */
const ext = globalThis.browser ?? globalThis.chrome;
const HOST_NAME = "com.mmsuo.intranetpass";
const PAIRING_STORAGE_KEY = "intranetpassLoopbackPairing";

const HOST_NOT_FOUND_MSG =
  "未找到本机宿主。请打开桌面应用 → 完整设置 → 浏览器 → 注册，然后重启浏览器。";
const APP_UNAVAILABLE_MSG =
  "桌面应用未运行或已从托盘退出。请从托盘打开或重新启动。";
const VAULT_LOCKED_MSG = "保险库已锁定。请先在桌面应用中解锁，再选择账号。";

/** @type {{ host: string, port: number, token: string, rpcPath: string } | null} */
let cachedPairing = null;
/** @type {chrome.runtime.Port | null} */
let nativePort = null;
/** @type {Map<string, { resolve: (v: any) => void, reject: (e: Error) => void, timer: ReturnType<typeof setTimeout> }>} */
const pendingNative = new Map();
const NATIVE_RPC_TIMEOUT_MS = 20000;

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

function pairingFromResponse(response) {
  if (!response || typeof response.loopbackPort !== "number") return null;
  if (!response.loopbackToken || typeof response.loopbackToken !== "string") return null;
  if (response.appRunning === false) return null;
  return {
    host: typeof response.loopbackHost === "string" && response.loopbackHost
      ? response.loopbackHost
      : "127.0.0.1",
    port: response.loopbackPort,
    token: response.loopbackToken,
    rpcPath:
      typeof response.loopbackRpcPath === "string" && response.loopbackRpcPath
        ? response.loopbackRpcPath
        : "/v1/rpc",
  };
}

function rememberPairing(response) {
  const next = pairingFromResponse(response);
  if (!next) return;
  cachedPairing = next;
  const store = ext.storage && ext.storage.session;
  if (store && typeof store.set === "function") {
    store.set({ [PAIRING_STORAGE_KEY]: next }).catch(() => {});
  }
}

function clearPairing() {
  cachedPairing = null;
  const store = ext.storage && ext.storage.session;
  if (store && typeof store.remove === "function") {
    store.remove(PAIRING_STORAGE_KEY).catch(() => {});
  }
}

async function loadPairingFromSession() {
  if (cachedPairing) return cachedPairing;
  const store = ext.storage && ext.storage.session;
  if (!store || typeof store.get !== "function") return null;
  try {
    const bag = await store.get(PAIRING_STORAGE_KEY);
    const value = bag && bag[PAIRING_STORAGE_KEY];
    if (
      value &&
      typeof value.port === "number" &&
      typeof value.token === "string" &&
      value.token
    ) {
      cachedPairing = {
        host: typeof value.host === "string" && value.host ? value.host : "127.0.0.1",
        port: value.port,
        token: value.token,
        rpcPath: typeof value.rpcPath === "string" && value.rpcPath ? value.rpcPath : "/v1/rpc",
      };
      return cachedPairing;
    }
  } catch (_error) {
    // session storage optional
  }
  return null;
}

function rejectAllPending(error) {
  for (const [, waiter] of pendingNative) {
    clearTimeout(waiter.timer);
    waiter.reject(error);
  }
  pendingNative.clear();
}

function ensureNativePort() {
  if (nativePort) return nativePort;
  const port = ext.runtime.connectNative(HOST_NAME);
  nativePort = port;
  port.onMessage.addListener((message) => {
    const requestId = message && message.requestId;
    if (typeof requestId !== "string") return;
    const waiter = pendingNative.get(requestId);
    if (!waiter) return;
    pendingNative.delete(requestId);
    clearTimeout(waiter.timer);
    rememberPairing(message);
    waiter.resolve(message);
  });
  port.onDisconnect.addListener(() => {
    const raw =
      (ext.runtime.lastError && ext.runtime.lastError.message) ||
      "Native Messaging disconnected";
    nativePort = null;
    rejectAllPending(
      Object.assign(new Error(mapNativeError(raw)), { nativeUnavailable: true }),
    );
  });
  return port;
}

function rpcNative(type, extra) {
  return new Promise((resolve, reject) => {
    const requestId = nextId();
    const request = { type, requestId, ...(extra || {}) };
    const timer = setTimeout(() => {
      if (!pendingNative.has(requestId)) return;
      pendingNative.delete(requestId);
      const failure = new Error(HOST_NOT_FOUND_MSG);
      failure.nativeUnavailable = true;
      reject(failure);
    }, NATIVE_RPC_TIMEOUT_MS);
    pendingNative.set(requestId, { resolve, reject, timer });
    try {
      ensureNativePort().postMessage(request);
    } catch (error) {
      pendingNative.delete(requestId);
      clearTimeout(timer);
      nativePort = null;
      const failure = new Error(mapNativeError(error && error.message));
      failure.nativeUnavailable = true;
      reject(failure);
    }
  });
}

async function rpcLoopback(pairing, type, extra) {
  const request = { type, requestId: nextId(), ...(extra || {}) };
  const url = `http://${pairing.host}:${pairing.port}${pairing.rpcPath}`;
  const response = await fetch(url, {
    method: "POST",
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "X-IntranetPass-Token": pairing.token,
    },
    body: JSON.stringify(request),
  });
  if (response.status === 401) {
    clearPairing();
    throw new Error(APP_UNAVAILABLE_MSG);
  }
  if (!response.ok) {
    throw new Error(`Loopback bridge HTTP ${response.status}`);
  }
  const json = await response.json();
  rememberPairing(json);
  return json;
}

/**
 * 优先 loopback（热路径），失败再 connectNative（可多消息复用同一 JVM）。
 * @param {string} type BridgeProtocol 请求 type（如 lookupCredentials）
 * @param {object} [extra] 其余字段（host / id / username …）
 */
async function rpc(type, extra) {
  const pairing = (await loadPairingFromSession()) || cachedPairing;
  if (pairing) {
    try {
      return await rpcLoopback(pairing, type, extra);
    } catch (_error) {
      clearPairing();
      // fall through to Native Messaging
    }
  }

  try {
    return await rpcNative(type, extra);
  } catch (error) {
    const failure = error instanceof Error ? error : new Error(HOST_NOT_FOUND_MSG);
    if (!failure.nativeUnavailable) {
      failure.nativeUnavailable = true;
      failure.message = mapNativeError(failure.message);
    }
    throw failure;
  }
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
    clearPairing();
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
    clearPairing();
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
    clearPairing();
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

  if (message.type === "ipass.rpc") {
    const rpcType = typeof message.rpcType === "string" ? message.rpcType : "";
    if (!rpcType) {
      sendResponse({ type: "error", ok: false, message: "缺少 rpcType。" });
      return false;
    }
    const payload = {};
    if (typeof message.host === "string") payload.host = message.host;
    if (typeof message.id === "string") payload.id = message.id;
    if (typeof message.title === "string") payload.title = message.title;
    if (typeof message.username === "string") payload.username = message.username;
    if (typeof message.password === "string") payload.password = message.password;
    rpc(rpcType, payload)
      .then((result) => sendResponse(result))
      .catch((error) => {
        sendResponse({
          type: "error",
          ok: false,
          code: "APP_UNAVAILABLE",
          message: error && error.message ? error.message : HOST_NOT_FOUND_MSG,
          nativeUnavailable: !!(error && error.nativeUnavailable),
        });
      });
    return true;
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
