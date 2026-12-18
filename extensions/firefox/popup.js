const ext = globalThis.browser ?? globalThis.chrome;
const HOST_NAME = "com.mmsuo.intranetpass";

const HOST_NOT_FOUND_MSG =
  "未找到本机宿主。请打开桌面应用 → 扩展 → 注册，然后重启浏览器。";
const APP_UNAVAILABLE_MSG =
  "桌面应用未运行或已从托盘退出。请从托盘打开或重新启动。";
const VAULT_LOCKED_MSG = "保险库已锁定。请先在桌面应用中解锁，再点击图标。";

const hostEl = document.getElementById("host");
const statusEl = document.getElementById("status");
const toastEl = document.getElementById("toast");
const accountsEl = document.getElementById("accounts");
const retryEl = document.getElementById("retry");

let currentTab = null;
let lastCredential = null;
let toastTimer = 0;

function nextId() {
  return `ext-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function setStatus(message, kind) {
  statusEl.textContent = message;
  statusEl.className = `status${kind ? ` ${kind}` : ""}`;
}

function showToast(message, kind) {
  if (!toastEl) return;
  toastEl.hidden = false;
  toastEl.textContent = message;
  toastEl.className = `toast${kind === "error" ? " error" : ""}`;
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    toastEl.hidden = true;
    toastEl.textContent = "";
    toastTimer = 0;
  }, 1600);
}

async function copyText(text) {
  const value = text == null ? "" : String(text);
  if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
    try {
      await navigator.clipboard.writeText(value);
      return;
    } catch (_error) {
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

async function copyCredentialField(credential, field) {
  const isUser = field === "username";
  const value = isUser ? credential.username : credential.password;
  if (value == null || String(value) === "") {
    showToast(isUser ? "没有可复制的账号。" : "没有可复制的密码。", "error");
    return;
  }
  try {
    await copyText(value);
    showToast(isUser ? "已复制账号" : "已复制密码");
  } catch (_error) {
    showToast("复制失败，请手动选择。", "error");
  }
}

/**
 * Align with desktop HostMatcher.normalize for http(s) page URLs:
 * lowercase hostname, strip port / path / userinfo.
 */
function normalizePageHost(url) {
  let parsed;
  try {
    parsed = new URL(url);
  } catch (error) {
    return null;
  }
  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return null;
  const host = (parsed.hostname || "").toLowerCase().replace(/^\[|\]$/g, "");
  return host || null;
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
  // Never surface raw English browser host-not-found variants alone.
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

async function activeTab() {
  const tabs = await ext.tabs.query({ active: true, currentWindow: true });
  return tabs && tabs[0] ? tabs[0] : null;
}

async function injectFiller(tabId) {
  await ext.scripting.executeScript({
    target: { tabId },
    files: ["content-fill.js"],
  });
}

async function fillTab(tabId, credential) {
  await injectFiller(tabId);
  const results = await ext.scripting.executeScript({
    target: { tabId },
    func: (username, password) => {
      if (typeof globalThis.intranetPassFill !== "function") {
        return { ok: false, reason: "filler-missing" };
      }
      return globalThis.intranetPassFill(username, password);
    },
    args: [credential.username, credential.password],
  });
  return results && results[0] ? results[0].result : { ok: false, reason: "no-result" };
}

function renderAccounts(credentials) {
  accountsEl.innerHTML = "";
  if (!credentials.length) {
    accountsEl.hidden = true;
    return;
  }
  credentials.forEach((credential) => {
    const item = document.createElement("li");
    item.className = "account";

    const button = document.createElement("button");
    button.type = "button";
    button.className = "fill";
    const title = document.createElement("span");
    title.className = "title";
    title.textContent = credential.title || credential.host || "已保存账号";
    const user = document.createElement("span");
    user.className = "user";
    user.textContent = credential.username || "(无用户名)";
    button.append(title, user);
    button.addEventListener("click", () => {
      fillSelected(credential);
    });

    const actions = document.createElement("div");
    actions.className = "copy-actions";
    const copyUser = document.createElement("button");
    copyUser.type = "button";
    copyUser.textContent = "复制账号";
    copyUser.addEventListener("click", (event) => {
      event.preventDefault();
      event.stopPropagation();
      copyCredentialField(credential, "username");
    });
    const copyPass = document.createElement("button");
    copyPass.type = "button";
    copyPass.textContent = "复制密码";
    copyPass.addEventListener("click", (event) => {
      event.preventDefault();
      event.stopPropagation();
      copyCredentialField(credential, "password");
    });
    actions.append(copyUser, copyPass);

    item.append(button, actions);
    accountsEl.append(item);
  });
  // Keep the list visible even for a single match so copy actions stay available.
  accountsEl.hidden = false;
}

function describeFill(result) {
  if (!result || !result.ok) {
    if (result && result.reason === "no-password-field") {
      return { message: "当前页没有找到密码框，未填充。", kind: "error" };
    }
    return { message: "无法在当前页填充。请打开内网登录页后再点击图标。", kind: "error" };
  }
  if (result.filledUsername) {
    return { message: "已填充用户名和密码。", kind: "ok" };
  }
  return { message: "已填充密码，但没有找到用户名框。", kind: "ok" };
}

async function fillSelected(credential) {
  lastCredential = credential;
  retryEl.hidden = false;
  try {
    const result = await fillTab(currentTab.id, credential);
    const described = describeFill(result);
    setStatus(described.message, described.kind);
  } catch (error) {
    setStatus(error && error.message ? error.message : "填充失败。", "error");
  }
}

function noMatchMessage(normalizedHost) {
  return `没有匹配 ${normalizedHost} 的凭据。请在桌面应用凭据页保存该 host（可粘贴完整登录 URL）。`;
}

async function run() {
  accountsEl.hidden = true;
  retryEl.hidden = true;
  lastCredential = null;
  setStatus("正在向本机桌面应用查询…");

  currentTab = await activeTab();
  if (!currentTab || !currentTab.url) {
    hostEl.textContent = "没有活动标签页";
    setStatus("无法读取当前标签页。", "error");
    return;
  }

  const host = normalizePageHost(currentTab.url);
  if (!host) {
    hostEl.textContent = currentTab.url;
    setStatus("当前页不是 http/https 内网站点，未填充。", "error");
    return;
  }
  hostEl.textContent = host;

  let status;
  try {
    status = await rpc("getStatus");
  } catch (error) {
    setStatus(
      error && error.message ? error.message : HOST_NOT_FOUND_MSG,
      "error",
    );
    return;
  }

  if (status.appRunning === false || status.code === "APP_UNAVAILABLE") {
    setStatus(
      status.message && /[\u4e00-\u9fff]/.test(status.message)
        ? status.message
        : APP_UNAVAILABLE_MSG,
      "error",
    );
    return;
  }
  if (status.unlocked !== true) {
    setStatus(VAULT_LOCKED_MSG, "error");
    return;
  }

  let lookup;
  try {
    lookup = await rpc("lookupCredentials", { host });
  } catch (error) {
    setStatus(
      error && error.message ? mapNativeError(error.message) : "凭据查询失败。",
      "error",
    );
    return;
  }
  if (lookup.code === "APP_UNAVAILABLE" || lookup.appRunning === false) {
    setStatus(APP_UNAVAILABLE_MSG, "error");
    return;
  }
  if (lookup.type === "error" && lookup.code === "LOCKED") {
    setStatus(VAULT_LOCKED_MSG, "error");
    return;
  }
  if (lookup.allowed === false) {
    setStatus(`当前站点 ${host} 无法识别为有效 host，未填充。`, "error");
    return;
  }

  const matchHost = lookup.normalizedHost || host;
  const credentials = Array.isArray(lookup.credentials) ? lookup.credentials : [];
  if (!credentials.length) {
    setStatus(noMatchMessage(matchHost), "error");
    return;
  }

  renderAccounts(credentials);
  if (credentials.length === 1) {
    await fillSelected(credentials[0]);
    return;
  }
  setStatus("该站点有多条凭据。请选择要填充的账号。");
}

retryEl.addEventListener("click", () => {
  if (lastCredential) fillSelected(lastCredential);
});

run().catch((error) => {
  setStatus(
    error && error.message ? mapNativeError(error.message) : "扩展查询失败。",
    "error",
  );
});
