import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { browser } from "wxt/browser";
import { fillPair, type FillResult, type LoginPair } from "@/lib/fill";
import {
  HOST_NOT_FOUND_MSG,
  VAULT_LOCKED_MSG,
  errorMessage,
  normalizePageHost,
  type Credential,
  type ExtensionMessage,
  type LookupResult,
  type MutationResult,
} from "@/lib/protocol";
import { statusTone, toastTone, type Tone as StatusKind } from "@/lib/tone";

const INPUT_CLASS =
  "mt-1 block w-full rounded-sm border border-line bg-surface px-2 py-1.5 text-sm text-ink";
const FORM_BUTTON_CLASS =
  "flex-1 cursor-pointer rounded-sm border px-2 py-1.75 text-center text-sm";

const LOOKUP_BUSY_MSG = "正在向本机桌面应用查询…";
const PICK_ACCOUNT_MSG = "选择要填充的账号";
const NO_HTTP_MSG = "当前页不是 http/https 内网站点，无法查询凭据。";

export interface AnchorRect {
  top: number;
  left: number;
  bottom: number;
  right: number;
}

interface Message {
  text: string;
  kind: StatusKind;
}

interface AddForm {
  host: string;
  title: string;
  username: string;
  password: string;
}

function noMatchMessage(normalizedHost: string): string {
  return `没有匹配 ${normalizedHost} 的凭据。可点击「添加凭据」。`;
}

function describeFill(result: FillResult): Message {
  if (!result.ok) {
    if (result.reason === "no-password-field") {
      return { text: "当前页没有找到密码框，未填充。", kind: "error" };
    }
    return { text: "无法在当前页填充。", kind: "error" };
  }
  if (result.filledUsername) {
    return { text: "已填充用户名和密码。", kind: "ok" };
  }
  return { text: "已填充密码，但没有找到用户名框。", kind: "ok" };
}

/** 经 background 转发；内容脚本不能直接连接 Native Messaging。 */
function sendRpcMessage<T>(message: ExtensionMessage): Promise<T> {
  return browser.runtime.sendMessage(message);
}

interface PanelProps {
  pair: LoginPair;
  anchor: AnchorRect;
  onClose: () => void;
}

export default function Panel({ pair, anchor, onClose }: PanelProps) {
  const [host] = useState(() => normalizePageHost(location.href));
  const [status, setStatus] = useState<Message>({ text: LOOKUP_BUSY_MSG, kind: "" });
  const [toast, setToast] = useState<Message | null>(null);
  const [credentials, setCredentials] = useState<Credential[]>([]);
  const [addVisible, setAddVisible] = useState(true);
  const [form, setForm] = useState<AddForm | null>(null);
  const [formError, setFormError] = useState("");

  const panelRef = useRef<HTMLDivElement>(null);
  const toastTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const closeTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  /** 面板优先放在图标下方、右对齐；放不下时上移或贴边。 */
  useLayoutEffect(() => {
    const panel = panelRef.current;
    if (!panel) return;
    const panelRect = panel.getBoundingClientRect();
    let top = anchor.bottom + 6;
    let left = anchor.right - panelRect.width;
    if (left < 8) left = 8;
    if (left + panelRect.width > window.innerWidth - 8) {
      left = Math.max(8, window.innerWidth - panelRect.width - 8);
    }
    if (top + panelRect.height > window.innerHeight - 8) {
      top = Math.max(8, anchor.top - panelRect.height - 6);
    }
    panel.style.top = `${Math.round(top)}px`;
    panel.style.left = `${Math.round(left)}px`;
  });

  function setPanelStatus(text: string, kind: StatusKind = "") {
    setStatus({ text, kind });
  }

  function showToast(text: string, kind: StatusKind = "") {
    setToast({ text, kind });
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

  async function lookupCredentials(pageHost: string): Promise<LookupResult> {
    return sendRpcMessage<LookupResult>({ type: "ipass.lookup", host: pageHost });
  }

  useEffect(() => {
    let active = true;

    async function initialLookup(pageHost: string) {
      let response: LookupResult | undefined;
      try {
        response = await lookupCredentials(pageHost);
      } catch (error) {
        if (!active) return;
        setPanelStatus(errorMessage(error) || HOST_NOT_FOUND_MSG, "error");
        setAddVisible(false);
        return;
      }
      if (!active) return;
      if (!response || !response.ok) {
        setPanelStatus(response?.message || HOST_NOT_FOUND_MSG, "error");
        if (response?.code === "LOCKED") setAddVisible(false);
        return;
      }
      const matchHost = response.normalizedHost || pageHost;
      const found = Array.isArray(response.credentials) ? response.credentials : [];
      if (!found.length) {
        setPanelStatus(noMatchMessage(matchHost), "error");
      } else {
        setPanelStatus(PICK_ACCOUNT_MSG);
        setCredentials(found);
      }
    }

    if (!host) {
      setPanelStatus(NO_HTTP_MSG, "error");
      setAddVisible(false);
    } else {
      initialLookup(host).catch((error: unknown) => {
        if (active) setPanelStatus(errorMessage(error) || HOST_NOT_FOUND_MSG, "error");
      });
    }

    return () => {
      active = false;
      if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
      if (closeTimerRef.current) clearTimeout(closeTimerRef.current);
    };
  }, [host]);

  async function refreshCredentials(pageHost: string) {
    hideForm();
    setPanelStatus(LOOKUP_BUSY_MSG);
    let response: LookupResult | undefined;
    try {
      response = await lookupCredentials(pageHost);
    } catch (error) {
      setPanelStatus(errorMessage(error) || HOST_NOT_FOUND_MSG, "error");
      return;
    }
    if (!response || !response.ok) {
      setPanelStatus(response?.message || HOST_NOT_FOUND_MSG, "error");
      return;
    }
    const matchHost = response.normalizedHost || pageHost;
    const found = Array.isArray(response.credentials) ? response.credentials : [];
    setCredentials(found);
    setPanelStatus(found.length ? PICK_ACCOUNT_MSG : noMatchMessage(matchHost), found.length ? "" : "error");
  }

  /** 点账号行：用打开面板时绑定的那对字段填充（避免多登录块填错框）。 */
  function fillFromCredential(credential: Credential) {
    const result = fillPair(pair.usernameInput, pair.passwordInput, credential.username, credential.password);
    const described = describeFill(result);
    setPanelStatus(described.text, described.kind);
    if (result.ok) {
      closeTimerRef.current = setTimeout(onClose, 450);
    }
  }

  async function saveForm() {
    if (!form || !host) return;
    const siteHost = form.host.trim();
    const title = form.title.trim();
    const username = form.username.trim();
    const password = form.password;
    if (!siteHost) {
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

    let response: MutationResult | undefined;
    try {
      response = await sendRpcMessage<MutationResult>({
        type: "ipass.addCredential",
        host: siteHost,
        title: title || undefined,
        username,
        password,
      });
    } catch (error) {
      setFormError(errorMessage(error) || "保存失败。");
      return;
    }
    if (!response || !response.ok) {
      setFormError(response?.message || "保存失败。");
      if (response?.code === "LOCKED") setPanelStatus(VAULT_LOCKED_MSG, "error");
      return;
    }
    showToast("已添加凭据");
    await refreshCredentials(host);
  }

  function updateForm(field: keyof AddForm, value: string) {
    setForm((previous) => (previous ? { ...previous, [field]: value } : previous));
  }

  function stop(event: { preventDefault: () => void; stopPropagation: () => void }) {
    event.preventDefault();
    event.stopPropagation();
  }

  return (
    <div
      ref={panelRef}
      className="pointer-events-auto fixed z-2147483647 max-h-[min(420px,calc(100vh-16px))] w-75 max-w-[calc(100vw-16px)] overflow-auto rounded-lg border border-line-soft bg-surface p-3 text-sm leading-[1.45] text-ink shadow-[0_10px_28px_rgba(15,23,42,0.18)]"
      role="dialog"
      aria-label="1Key"
    >
      <span className="text-base font-[650]">1Key</span>
      <span className="ml-2 text-xs break-all text-muted">{host ?? location.href}</span>
      <div className={`m-2 text-xs ${statusTone(status.kind)}`}>{status.text}</div>
      {toast && (
        <div className={`mb-2 rounded-md border px-2.5 py-1.5 text-xs leading-[1.4] ${toastTone(toast.kind)}`}>
          {toast.text}
        </div>
      )}
      {form && (
        <div className="mb-2 rounded-md border border-line bg-white p-2.5">
          <div className="mb-2 font-semibold">添加凭据</div>
          <label className="mb-2 block text-xs text-muted">
            站点
            <input
              className={INPUT_CLASS}
              type="text"
              value={form.host}
              onChange={(event) => updateForm("host", event.target.value)}
            />
          </label>
          <label className="mb-2 block text-xs text-muted">
            名称（可选）
            <input
              className={INPUT_CLASS}
              type="text"
              value={form.title}
              onChange={(event) => updateForm("title", event.target.value)}
            />
          </label>
          <label className="mb-2 block text-xs text-muted">
            用户名
            <input
              className={INPUT_CLASS}
              type="text"
              value={form.username}
              onChange={(event) => updateForm("username", event.target.value)}
            />
          </label>
          <label className="mb-2 block text-xs text-muted">
            密码
            <input
              className={INPUT_CLASS}
              type="password"
              value={form.password}
              onChange={(event) => updateForm("password", event.target.value)}
            />
          </label>
          {formError && <div className="mb-2 text-xs text-danger">{formError}</div>}
          <div className="flex gap-2">
            <button
              type="button"
              className={`${FORM_BUTTON_CLASS} border-brand-dark bg-brand text-white`}
              onClick={(event) => {
                stop(event);
                saveForm().catch((error: unknown) => setFormError(errorMessage(error) || "保存失败。"));
              }}
            >
              保存
            </button>
            <button
              type="button"
              className={`${FORM_BUTTON_CLASS} border-line bg-surface text-ink`}
              onClick={(event) => {
                stop(event);
                hideForm();
              }}
            >
              取消
            </button>
          </div>
        </div>
      )}
      <ul className="flex flex-col gap-1.5">
        {credentials.map((credential) => (
          <li key={credential.id} className="overflow-hidden rounded-md border border-line bg-white">
            <button
              type="button"
              className="flex w-full cursor-pointer items-center justify-start gap-4 bg-white p-1 hover:bg-hover"
              onClick={(event) => {
                stop(event);
                fillFromCredential(credential);
              }}
            >
              <span className="text-sm font-semibold">
                {credential.username}
              </span>
              <span className="text-xs text-muted">{credential.title}</span>
            </button>
          </li>
        ))}
      </ul>
      {addVisible && (
        <button
          type="button"
          className="mt-2 block w-full cursor-pointer rounded-md border border-brand-dark bg-brand px-2.5 py-2 text-center text-sm text-white"
          onClick={(event) => {
            stop(event);
            setForm({ host: host || "", title: "", username: "", password: "" });
            setFormError("");
          }}
        >
          添加凭据
        </button>
      )}
    </div>
  );
}
