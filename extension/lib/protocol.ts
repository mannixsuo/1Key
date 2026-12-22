/**
 * 扩展内共享的桌面 RPC 契约（见 ipc/native-messaging-protocol.json）与用户可见文案。
 */

export const HOST_NOT_FOUND_MSG =
  "未找到本机宿主。请打开桌面应用 → 完整设置 → 浏览器 → 注册，然后重启浏览器。";
export const APP_UNAVAILABLE_MSG =
  "桌面应用未运行或已从托盘退出。请从托盘打开或重新启动。";
export const VAULT_LOCKED_MSG = "保险库已锁定。请先在桌面应用中解锁，再选择账号。";

export type RpcType =
  | "ping"
  | "getStatus"
  | "lookupCredentials"
  | "addCredential"
  | "updateCredential"
  | "deleteCredential";

export type MutationType = "addCredential" | "updateCredential" | "deleteCredential";

export interface Credential {
  id: string;
  title?: string;
  host?: string;
  username?: string;
  password?: string;
}

/** 桌面端各类响应（pong / status / credentials / credentialSaved / error）字段的并集。 */
export interface BridgeResponse {
  type?: string;
  requestId?: string;
  ok?: boolean;
  code?: string;
  message?: string;
  unlocked?: boolean;
  appRunning?: boolean;
  allowed?: boolean;
  host?: string;
  normalizedHost?: string | null;
  credential?: Credential | null;
  credentials?: Credential[];
  nativeUnavailable?: boolean;
  loopbackHost?: string;
  loopbackPort?: number;
  loopbackToken?: string;
  loopbackRpcPath?: string;
}

export interface CredentialFields {
  id?: string;
  host?: string;
  title?: string;
  username?: string;
  password?: string;
}

/** 内容脚本 / popup → background 的消息。 */
export type ExtensionMessage =
  | ({ type: "ipass.rpc"; rpcType: RpcType } & CredentialFields)
  | { type: "ipass.lookup"; host: string }
  | ({ type: `ipass.${MutationType}` } & CredentialFields);

export interface LookupResult {
  ok: boolean;
  code?: string;
  message?: string;
  host?: string;
  normalizedHost?: string;
  credentials?: Credential[];
}

export interface MutationResult {
  ok: boolean;
  code?: string;
  message?: string;
  type?: string;
  credential?: Credential | null;
  credentials?: Credential[];
  normalizedHost?: string | null;
}

export class NativeUnavailableError extends Error {
  readonly nativeUnavailable = true;
}

export function errorMessage(error: unknown): string | undefined {
  return error instanceof Error && error.message ? error.message : undefined;
}

/** 把浏览器原始 NM 英文错误映射成可操作的中文引导（宿主未注册 / 应用未运行）。 */
export function mapNativeError(rawMessage: string | null | undefined): string {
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
  // Never surface raw English browser host-not-found variants alone.
  if (/native messaging/i.test(text) && /host/i.test(text)) {
    return HOST_NOT_FOUND_MSG;
  }
  return text;
}

/**
 * 与桌面 HostMatcher 对齐：仅 http(s)，小写主机名；非默认端口保留。
 * `URL.port` 在默认端口（http 80 / https 443）时为空。IPv6 带端口时写成 `[addr]:port`。
 */
export function normalizePageHost(url: string): string | null {
  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    return null;
  }
  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return null;
  const host = (parsed.hostname || "").toLowerCase().replace(/^\[|\]$/g, "");
  if (!host) return null;
  if (!parsed.port) return host;
  return host.includes(":") ? `[${host}]:${parsed.port}` : `${host}:${parsed.port}`;
}
