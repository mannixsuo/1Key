/**
 * 工具栏弹窗：对当前标签页 host 查库 → 列表复制 / CRUD（不在页面内填充）。
 * 与内容脚本共用同一桌面 RPC 契约，经 background 转发。
 */
import { useEffect, useRef, useState } from "react";
import { browser } from "wxt/browser";
import {
  APP_UNAVAILABLE_MSG,
  HOST_NOT_FOUND_MSG,
  NativeUnavailableError,
  errorMessage,
  mapNativeError,
  normalizePageHost,
  type BridgeResponse,
  type Credential,
  type CredentialFields,
  type RpcType,
} from "@/lib/protocol";
import { statusTone, toastTone, type Tone as StatusKind } from "@/lib/tone";

const VAULT_LOCKED_MSG = "保险库已锁定。请先在桌面应用中解锁，再点击图标。";

const ROW_ACTION_CLASS =
  "flex-[1_1_calc(20%-6px)] cursor-pointer rounded-sm border border-line bg-surface px-1.5 py-1.25 text-xs text-ink hover:bg-white";
const INPUT_CLASS =
  "mt-1 block w-full rounded-sm border border-line bg-surface px-2 py-1.5 text-sm text-ink";
const FORM_BUTTON_CLASS =
  "w-full cursor-pointer rounded-sm border border-line px-2.5 py-2 text-center";

interface Status {
  message: string;
  kind: StatusKind;
}

interface Toast {
  message: string;
  kind: StatusKind;
}

interface FormState {
  mode: "add" | "edit";
  editingId: string | null;
  host: string;
  title: string;
  username: string;
  password: string;
}

/** 优先 Clipboard API；失败回退 execCommand（扩展 popup 在部分环境仍需要）。 */
async function copyText(text: string | null | undefined): Promise<void> {
  const value = text == null ? "" : String(text);
  if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
    try {
      await navigator.clipboard.writeText(value);
      return;
    } catch {
      // Fall through to execCommand for older hosts / denied clipboard.
    }
  }
  const area = document.createElement("textarea");
  area.value = value;
  area.setAttribute("readonly", "");
  area.style.position = "fixed";
  area.style.left = "-9999px";
  document.body.appendChild(area);
  area.select();
  const ok = document.execCommand("copy");
  area.remove();
  if (!ok) throw new Error("copy-failed");
}

function mapRpcFailure(response: BridgeResponse | null | undefined): string {
  if (!response) return HOST_NOT_FOUND_MSG;
  if (response.code === "LOCKED" || response.unlocked === false) {
    return VAULT_LOCKED_MSG;
  }
  if (response.code === "APP_UNAVAILABLE" || response.appRunning === false) {
    return APP_UNAVAILABLE_MSG;
  }
  if (response.code === "INVALID_HOST") {
    return "站点无效。请填写可规范化的 host（可粘贴完整登录 URL）。";
  }
  if (response.code === "NOT_FOUND") {
    return "找不到该凭据，可能已被删除。";
  }
  if (response.message && /[\u4e00-\u9fff]/.test(response.message)) {
    return response.message;
  }
  if (response.code === "INVALID_REQUEST") {
    return "请填写用户名和密码。";
  }
  return response.message ? mapNativeError(response.message) : "操作失败。";
}

/** 经 background 热路径 RPC（loopback / 长连接 NM），避免 popup 每次 sendNativeMessage 冷启 JVM。 */
async function rpc(type: RpcType, extra?: CredentialFields): Promise<BridgeResponse> {
  let response: BridgeResponse | undefined;
  try {
    response = await browser.runtime.sendMessage({ type: "ipass.rpc", rpcType: type, ...(extra || {}) });
  } catch (error) {
    throw new NativeUnavailableError(mapNativeError(errorMessage(error)));
  }
  if (!response) {
    throw new NativeUnavailableError(HOST_NOT_FOUND_MSG);
  }
  if (response.nativeUnavailable || (response.type === "error" && response.code === "APP_UNAVAILABLE")) {
    throw new NativeUnavailableError(mapNativeError(response.message || HOST_NOT_FOUND_MSG));
  }
  return response;
}

function noMatchMessage(normalizedHost: string): string {
  return `没有匹配 ${normalizedHost} 的凭据。可点击下方「添加凭据」。`;
}

export default function App() {
  const [hostText, setHostText] = useState("正在读取当前站点…");
  const [status, setStatusState] = useState<Status>({ message: "正在向本机桌面应用查询…", kind: "" });
  const [toast, setToast] = useState<Toast | null>(null);
  const [credentials, setCredentials] = useState<Credential[]>([]);
  const [accountsVisible, setAccountsVisible] = useState(false);
  const [actionsVisible, setActionsVisible] = useState(false);
  const [form, setForm] = useState<FormState | null>(null);
  const [formError, setFormError] = useState("");
  const [saving, setSaving] = useState(false);

  const currentHostRef = useRef<string | null>(null);
  const vaultReadyRef = useRef(false);
  const toastTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const usernameInputRef = useRef<HTMLInputElement>(null);

  function setStatus(message: string, kind: StatusKind = "") {
    setStatusState({ message, kind });
  }

  function showToast(message: string, kind: StatusKind = "") {
    setToast({ message, kind });
    if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    toastTimerRef.current = setTimeout(() => {
      setToast(null);
      toastTimerRef.current = null;
    }, 1600);
  }

  function hideForm() {
    setForm(null);
    setFormError("");
  }

  function showForm(mode: "add" | "edit", credential?: Credential) {
    const currentHost = currentHostRef.current;
    setForm({
      mode,
      editingId: mode === "edit" && credential ? credential.id : null,
      host: credential ? credential.host || currentHost || "" : currentHost || "",
      title: credential ? credential.title || "" : "",
      username: credential ? credential.username || "" : "",
      password: credential ? credential.password || "" : "",
    });
    setFormError("");
  }

  function lockOut(message: string) {
    setStatus(message, "error");
    vaultReadyRef.current = false;
    setActionsVisible(false);
  }

  async function copyCredentialField(credential: Credential, field: "username" | "password") {
    const isUser = field === "username";
    const value = isUser ? credential.username : credential.password;
    if (value == null || String(value) === "") {
      showToast(isUser ? "没有可复制的账号。" : "没有可复制的密码。", "error");
      return;
    }
    try {
      await copyText(value);
      showToast(isUser ? "已复制账号" : "已复制密码");
    } catch {
      showToast("复制失败，请手动选择。", "error");
    }
  }

  /** 查当前 host 凭据并渲染。 */
  async function loadCredentials() {
    const currentHost = currentHostRef.current || "";
    hideForm();
    setAccountsVisible(false);

    let lookup: BridgeResponse;
    try {
      lookup = await rpc("lookupCredentials", { host: currentHost });
    } catch (error) {
      const message = errorMessage(error);
      setStatus(message ? mapNativeError(message) : "凭据查询失败。", "error");
      return;
    }
    if (lookup.code === "APP_UNAVAILABLE" || lookup.appRunning === false) {
      lockOut(APP_UNAVAILABLE_MSG);
      return;
    }
    if (lookup.type === "error" && lookup.code === "LOCKED") {
      lockOut(VAULT_LOCKED_MSG);
      return;
    }
    if (lookup.allowed === false) {
      setStatus(`当前站点 ${currentHost} 无法识别为有效 host，未填充。`, "error");
      return;
    }

    const matchHost = lookup.normalizedHost || currentHost;
    const found = Array.isArray(lookup.credentials) ? lookup.credentials : [];
    setCredentials(found);
    setAccountsVisible(found.length > 0);
    setActionsVisible(true);

    if (!found.length) {
      setStatus(noMatchMessage(matchHost), "error");
      return;
    }
    setStatus("已找到匹配账号。可复制或编辑。");
  }

  /** 弹窗内添加/编辑保存；editingId 区分 update vs add。 */
  async function saveForm() {
    if (!form) return;
    const host = form.host.trim();
    const title = form.title.trim();
    const username = form.username.trim();
    const password = form.password;
    if (!host) {
      setFormError("请填写站点。");
      return;
    }
    if (!username) {
      setFormError("请填写用户名。");
      return;
    }
    if (!password) {
      setFormError("请填写密码。");
      return;
    }
    setFormError("");
    setSaving(true);
    try {
      const payload: CredentialFields = { host, title: title || undefined, username, password };
      const response = form.editingId
        ? await rpc("updateCredential", { ...payload, id: form.editingId })
        : await rpc("addCredential", payload);
      if (response.type === "error" || response.ok === false) {
        setFormError(mapRpcFailure(response));
        if (response.code === "LOCKED") {
          lockOut(VAULT_LOCKED_MSG);
        }
        return;
      }
      hideForm();
      showToast("已添加凭据");
      await loadCredentials();
    } catch (error) {
      setFormError(errorMessage(error) || "保存失败。");
    } finally {
      setSaving(false);
    }
  }

  async function deleteCredential(credential: Credential) {
    const label = credential.username || credential.title || credential.host || "该凭据";
    const confirmed = window.confirm(`确定删除「${label}」？此操作不可撤销。`);
    if (!confirmed) return;
    try {
      const response = await rpc("deleteCredential", { id: credential.id });
      if (response.type === "error" || response.ok === false) {
        setStatus(mapRpcFailure(response), "error");
        return;
      }
      showToast("已删除凭据");
      await loadCredentials();
    } catch (error) {
      setStatus(errorMessage(error) || "删除失败。", "error");
    }
  }

  /** 弹窗打开主流程：解析当前 tab host → getStatus 门禁 → 查库。 */
  async function run() {
    const tabs = await browser.tabs.query({ active: true, currentWindow: true });
    const currentTab = tabs[0];
    if (!currentTab || !currentTab.url) {
      setHostText("没有活动标签页");
      setStatus("无法读取当前标签页。", "error");
      return;
    }

    const host = normalizePageHost(currentTab.url);
    if (!host) {
      setHostText(currentTab.url);
      setStatus("当前页不是 http/https 内网站点，未填充。", "error");
      return;
    }
    currentHostRef.current = host;
    setHostText(host);

    let appStatus: BridgeResponse;
    try {
      appStatus = await rpc("getStatus");
    } catch (error) {
      setStatus(errorMessage(error) || HOST_NOT_FOUND_MSG, "error");
      return;
    }

    if (appStatus.appRunning === false || appStatus.code === "APP_UNAVAILABLE") {
      setStatus(
        appStatus.message && /[\u4e00-\u9fff]/.test(appStatus.message)
          ? appStatus.message
          : APP_UNAVAILABLE_MSG,
        "error",
      );
      return;
    }
    if (appStatus.unlocked !== true) {
      setStatus(VAULT_LOCKED_MSG, "error");
      return;
    }

    vaultReadyRef.current = true;
    await loadCredentials();
  }

  useEffect(() => {
    run().catch((error: unknown) => {
      const message = errorMessage(error);
      setStatus(message ? mapNativeError(message) : "扩展查询失败。", "error");
    });
    return () => {
      if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    };
  }, []);

  const formOpen = form !== null;
  const formMode = form?.mode;
  const formEditingId = form?.editingId;
  useEffect(() => {
    if (formOpen) usernameInputRef.current?.focus();
  }, [formOpen, formMode, formEditingId]);

  function updateForm(field: "host" | "title" | "username" | "password", value: string) {
    setForm((previous) => (previous ? { ...previous, [field]: value } : previous));
  }

  function onAdd() {
    if (!vaultReadyRef.current) {
      setStatus(VAULT_LOCKED_MSG, "error");
      return;
    }
    showForm("add");
  }

  return (
    <>
      <header>
        <h1 className="mb-1.5 text-lg font-bold">1Key</h1>
        <p className="mb-2.5 text-xs break-all text-muted">{hostText}</p>
      </header>
      <p
        className={`mb-2.5 rounded-md border px-2.5 py-2 text-sm leading-[1.45] ${statusTone(status.kind)}`}
        role="status"
      >
        {status.message}
      </p>
      {toast && (
        <p
          className={`mb-2.5 rounded-md border px-2.5 py-1.5 text-xs leading-[1.4] ${toastTone(toast.kind)}`}
          role="status"
        >
          {toast.message}
        </p>
      )}
      {accountsVisible && (
        <ul className="mb-2.5 flex flex-col gap-2">
          {credentials.map((credential) => (
            <li key={credential.id} className="overflow-hidden rounded-md border border-line bg-white">
              <button type="button" className="w-full cursor-pointer bg-white px-2.5 py-2 text-left">
                <span className="block text-sm font-semibold">
                  {credential.title || credential.host || "已保存账号"}
                </span>
                <span className="block text-xs text-muted">{credential.username || "(无用户名)"}</span>
              </button>
              <div className="flex flex-wrap gap-1.5 px-2 pb-2">
                <button
                  type="button"
                  className={`${ROW_ACTION_CLASS} hover:border-[#1656b0]`}
                  onClick={() => copyCredentialField(credential, "username")}
                >
                  复制账号
                </button>
                <button
                  type="button"
                  className={`${ROW_ACTION_CLASS} hover:border-[#1656b0]`}
                  onClick={() => copyCredentialField(credential, "password")}
                >
                  复制密码
                </button>
                <button
                  type="button"
                  className={`${ROW_ACTION_CLASS} hover:border-[#1656b0]`}
                  onClick={() => showForm("edit", credential)}
                >
                  编辑
                </button>
                <button
                  type="button"
                  className={`${ROW_ACTION_CLASS} hover:border-[#b91c1c] hover:text-danger`}
                  onClick={() => deleteCredential(credential)}
                >
                  删除
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}
      {form && (
        <div className="mb-2.5 rounded-md border border-line bg-white p-2.5">
          <p className="mb-2 text-sm font-semibold">{form.mode === "edit" ? "编辑凭据" : "添加凭据"}</p>
          <label className="mb-2 block text-xs text-muted">
            站点
            <input
              className={INPUT_CLASS}
              type="text"
              autoComplete="off"
              spellCheck={false}
              value={form.host}
              onChange={(event) => updateForm("host", event.target.value)}
            />
          </label>
          <label className="mb-2 block text-xs text-muted">
            名称（可选）
            <input
              className={INPUT_CLASS}
              type="text"
              autoComplete="off"
              value={form.title}
              onChange={(event) => updateForm("title", event.target.value)}
            />
          </label>
          <label className="mb-2 block text-xs text-muted">
            用户名
            <input
              ref={usernameInputRef}
              className={INPUT_CLASS}
              type="text"
              autoComplete="username"
              value={form.username}
              onChange={(event) => updateForm("username", event.target.value)}
            />
          </label>
          <label className="mb-2 block text-xs text-muted">
            密码
            <input
              className={INPUT_CLASS}
              type="password"
              autoComplete="current-password"
              value={form.password}
              onChange={(event) => updateForm("password", event.target.value)}
            />
          </label>
          {formError && <p className="mb-2 text-xs text-danger">{formError}</p>}
          <div className="flex gap-2">
            <button
              type="button"
              className={`${FORM_BUTTON_CLASS} bg-brand text-white hover:brightness-95`}
              disabled={saving}
              onClick={() => saveForm()}
            >
              保存
            </button>
            <button
              type="button"
              className={`${FORM_BUTTON_CLASS} bg-surface text-ink hover:bg-[#eef2f7]`}
              onClick={hideForm}
            >
              取消
            </button>
          </div>
        </div>
      )}
      {actionsVisible && (
        <div className="flex flex-col gap-2">
          <button
            type="button"
            className="w-full cursor-pointer rounded-md border border-line bg-white px-2.5 py-2 text-center"
            onClick={onAdd}
          >
            添加凭据
          </button>
        </div>
      )}
    </>
  );
}
