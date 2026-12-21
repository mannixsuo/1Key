/**
 * Service worker：扩展 ↔ 桌面应用 RPC 门面。
 *
 * 延迟策略（避免每次填充冷启动完整 JVM）：
 * 1. 优先用缓存的 loopback HTTP（首次 NM getStatus/ping 带回 pairing）；
 * 2. 否则用 connectNative 长连接（同一宿主进程处理多条消息）；
 * 3. popup / content 一律经本 SW，不再各自 sendNativeMessage。
 */
import { browser, type Browser } from "wxt/browser";
import { defineBackground } from "wxt/utils/define-background";
import {
  APP_UNAVAILABLE_MSG,
  HOST_NOT_FOUND_MSG,
  NativeUnavailableError,
  VAULT_LOCKED_MSG,
  errorMessage,
  mapNativeError,
  type BridgeResponse,
  type CredentialFields,
  type ExtensionMessage,
  type LookupResult,
  type MutationResult,
  type MutationType,
  type RpcType,
} from "@/lib/protocol";

const HOST_NAME = "com.mmsuo.1key";
const PAIRING_STORAGE_KEY = "intranetpassLoopbackPairing";
const NATIVE_RPC_TIMEOUT_MS = 20000;

interface Pairing {
  host: string;
  port: number;
  token: string;
  rpcPath: string;
}

interface PendingRequest {
  resolve: (value: BridgeResponse) => void;
  reject: (error: Error) => void;
  timer: ReturnType<typeof setTimeout>;
}

let cachedPairing: Pairing | null = null;
let nativePort: Browser.runtime.Port | null = null;
const pendingNative = new Map<string, PendingRequest>();

function nextId(): string {
  return `ext-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function pairingFromResponse(response: BridgeResponse | null | undefined): Pairing | null {
  if (!response || typeof response.loopbackPort !== "number") return null;
  if (!response.loopbackToken || typeof response.loopbackToken !== "string") return null;
  if (response.appRunning === false) return null;
  return {
    host:
      typeof response.loopbackHost === "string" && response.loopbackHost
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

function logStorageError(action: string, error: unknown): void {
  console.warn(`1Key: storage.session ${action} failed`, error);
}

function rememberPairing(response: BridgeResponse): void {
  const next = pairingFromResponse(response);
  if (!next) return;
  cachedPairing = next;
  browser.storage.session
    ?.set({ [PAIRING_STORAGE_KEY]: next })
    .catch((error: unknown) => logStorageError("set", error));
}

function clearPairing(): void {
  cachedPairing = null;
  browser.storage.session
    ?.remove(PAIRING_STORAGE_KEY)
    .catch((error: unknown) => logStorageError("remove", error));
}

async function loadPairingFromSession(): Promise<Pairing | null> {
  if (cachedPairing) return cachedPairing;
  const store = browser.storage.session;
  if (!store) return null;
  try {
    const bag = await store.get(PAIRING_STORAGE_KEY);
    const value = bag[PAIRING_STORAGE_KEY] as Partial<Pairing> | undefined;
    if (value && typeof value.port === "number" && typeof value.token === "string" && value.token) {
      cachedPairing = {
        host: typeof value.host === "string" && value.host ? value.host : "127.0.0.1",
        port: value.port,
        token: value.token,
        rpcPath: typeof value.rpcPath === "string" && value.rpcPath ? value.rpcPath : "/v1/rpc",
      };
      return cachedPairing;
    }
  } catch (error) {
    logStorageError("get", error);
  }
  return null;
}

function rejectAllPending(error: Error): void {
  for (const [, waiter] of pendingNative) {
    clearTimeout(waiter.timer);
    waiter.reject(error);
  }
  pendingNative.clear();
}

function ensureNativePort(): Browser.runtime.Port {
  if (nativePort) return nativePort;
  const port = browser.runtime.connectNative(HOST_NAME);
  nativePort = port;
  port.onMessage.addListener((message: BridgeResponse) => {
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
    const raw = browser.runtime.lastError?.message || "Native Messaging disconnected";
    nativePort = null;
    rejectAllPending(new NativeUnavailableError(mapNativeError(raw)));
  });
  return port;
}

function rpcNative(type: RpcType, extra?: CredentialFields): Promise<BridgeResponse> {
  return new Promise((resolve, reject) => {
    const requestId = nextId();
    const request = { type, requestId, ...(extra || {}) };
    const timer = setTimeout(() => {
      if (!pendingNative.has(requestId)) return;
      pendingNative.delete(requestId);
      reject(new NativeUnavailableError(HOST_NOT_FOUND_MSG));
    }, NATIVE_RPC_TIMEOUT_MS);
    pendingNative.set(requestId, { resolve, reject, timer });
    try {
      ensureNativePort().postMessage(request);
    } catch (error) {
      pendingNative.delete(requestId);
      clearTimeout(timer);
      nativePort = null;
      reject(new NativeUnavailableError(mapNativeError(errorMessage(error))));
    }
  });
}

async function rpcLoopback(
  pairing: Pairing,
  type: RpcType,
  extra?: CredentialFields,
): Promise<BridgeResponse> {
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
  const json = (await response.json()) as BridgeResponse;
  rememberPairing(json);
  return json;
}

/** 优先 loopback（热路径），失败再 connectNative（可多消息复用同一 JVM）。 */
async function rpc(type: RpcType, extra?: CredentialFields): Promise<BridgeResponse> {
  const pairing = (await loadPairingFromSession()) || cachedPairing;
  if (pairing) {
    try {
      return await rpcLoopback(pairing, type, extra);
    } catch (error) {
      console.warn("1Key: loopback RPC failed, falling back to Native Messaging", error);
      clearPairing();
    }
  }

  try {
    return await rpcNative(type, extra);
  } catch (error) {
    if (error instanceof NativeUnavailableError) throw error;
    throw new NativeUnavailableError(mapNativeError(errorMessage(error) || HOST_NOT_FOUND_MSG));
  }
}

/** 先 getStatus：应用未跑 / 库锁定则短路，避免 lookup 泄露半截错误。 */
async function ensureUnlocked(): Promise<{ ok: true } | { ok: false; code?: string; message: string }> {
  let status: BridgeResponse;
  try {
    status = await rpc("getStatus");
  } catch (error) {
    return { ok: false, message: errorMessage(error) || HOST_NOT_FOUND_MSG };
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

async function lookupForHost(host: string): Promise<LookupResult> {
  const gate = await ensureUnlocked();
  if (!gate.ok) return gate;

  let lookup: BridgeResponse;
  try {
    lookup = await rpc("lookupCredentials", { host });
  } catch (error) {
    const message = errorMessage(error);
    return { ok: false, message: message ? mapNativeError(message) : "凭据查询失败。" };
  }

  if (lookup.code === "APP_UNAVAILABLE" || lookup.appRunning === false) {
    clearPairing();
    return { ok: false, message: APP_UNAVAILABLE_MSG };
  }
  if (lookup.type === "error" && lookup.code === "LOCKED") {
    return { ok: false, code: "LOCKED", message: VAULT_LOCKED_MSG };
  }
  if (lookup.allowed === false) {
    return { ok: false, message: `当前站点 ${host} 无法识别为有效 host，未填充。` };
  }

  return {
    ok: true,
    host,
    normalizedHost: lookup.normalizedHost || host,
    credentials: Array.isArray(lookup.credentials) ? lookup.credentials : [],
  };
}

function mapMutationFailure(response: BridgeResponse | null | undefined): MutationResult {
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

/** 增删改入口：同样先 ensureUnlocked，再转发桌面 RPC。 */
async function mutateCredential(
  rpcType: MutationType,
  payload: CredentialFields,
): Promise<MutationResult> {
  const gate = await ensureUnlocked();
  if (!gate.ok) return gate;

  let response: BridgeResponse;
  try {
    response = await rpc(rpcType, payload);
  } catch (error) {
    const message = errorMessage(error);
    return { ok: false, message: message ? mapNativeError(message) : "操作失败。" };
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

/** 只转发字符串字段，忽略消息里的其他键。 */
function credentialFields(message: CredentialFields): CredentialFields {
  const payload: CredentialFields = {};
  if (typeof message.id === "string") payload.id = message.id;
  if (typeof message.host === "string") payload.host = message.host;
  if (typeof message.title === "string") payload.title = message.title;
  if (typeof message.username === "string") payload.username = message.username;
  if (typeof message.password === "string") payload.password = message.password;
  return payload;
}

const MUTATION_TYPES: readonly MutationType[] = [
  "addCredential",
  "updateCredential",
  "deleteCredential",
];

export default defineBackground(() => {
  /**
   * 内容脚本 / popup 消息总线。
   * 返回 true = 异步 sendResponse（MV3 必须），否则监听器会提前结束。
   */
  browser.runtime.onMessage.addListener(
    (rawMessage: unknown, _sender, sendResponse: (response: unknown) => void) => {
      const message = rawMessage as ExtensionMessage | null;
      if (!message || typeof message.type !== "string") {
        return false;
      }

      if (message.type === "ipass.rpc") {
        const rpcType = typeof message.rpcType === "string" ? message.rpcType : "";
        if (!rpcType) {
          sendResponse({ type: "error", ok: false, message: "缺少 rpcType。" });
          return false;
        }
        rpc(rpcType, credentialFields(message))
          .then((result) => sendResponse(result))
          .catch((error: unknown) => {
            sendResponse({
              type: "error",
              ok: false,
              code: "APP_UNAVAILABLE",
              message: errorMessage(error) || HOST_NOT_FOUND_MSG,
              nativeUnavailable: error instanceof NativeUnavailableError,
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
          .catch((error: unknown) => {
            sendResponse({ ok: false, message: errorMessage(error) || HOST_NOT_FOUND_MSG });
          });
        return true;
      }

      const rpcType = message.type.replace(/^ipass\./, "") as MutationType;
      if (MUTATION_TYPES.includes(rpcType)) {
        mutateCredential(rpcType, credentialFields(message as CredentialFields))
          .then((result) => sendResponse(result))
          .catch((error: unknown) => {
            sendResponse({ ok: false, message: errorMessage(error) || HOST_NOT_FOUND_MSG });
          });
        return true;
      }

      return false;
    },
  );
});
