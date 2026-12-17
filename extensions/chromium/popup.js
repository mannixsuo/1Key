const ext = globalThis.browser ?? globalThis.chrome;
const HOST_NAME = "com.mmsuo.intranetpass";

const hostEl = document.getElementById("host");
const statusEl = document.getElementById("status");
const accountsEl = document.getElementById("accounts");
const retryEl = document.getElementById("retry");

let currentTab = null;
let lastCredential = null;

function nextId() {
  return `ext-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function setStatus(message, kind) {
  statusEl.textContent = message;
  statusEl.className = `status${kind ? ` ${kind}` : ""}`;
}

function pageHost(url) {
  let parsed;
  try {
    parsed = new URL(url);
  } catch (error) {
    return null;
  }
  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return null;
  return parsed.host;
}

async function rpc(type, extra) {
  const request = { type, requestId: nextId(), ...(extra || {}) };
  let response;
  try {
    response = await ext.runtime.sendNativeMessage(HOST_NAME, request);
  } catch (error) {
    const failure = new Error(
      error && error.message
        ? error.message
        : "无法连接 Native Messaging 宿主。请先注册宿主并启动桌面应用。",
    );
    failure.nativeUnavailable = true;
    throw failure;
  }
  if (ext.runtime.lastError) {
    const failure = new Error(ext.runtime.lastError.message);
    failure.nativeUnavailable = true;
    throw failure;
  }
  if (!response) {
    const failure = new Error("Native Messaging 没有返回结果。请确认已注册宿主 com.mmsuo.intranetpass。");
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
    const button = document.createElement("button");
    button.type = "button";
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
    item.append(button);
    accountsEl.append(item);
  });
  accountsEl.hidden = credentials.length < 2;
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

  const host = pageHost(currentTab.url);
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
      error && error.message
        ? error.message
        : "无法连接 Native Messaging 宿主。请先注册宿主并启动桌面应用。",
      "error",
    );
    return;
  }

  if (status.appRunning === false) {
    setStatus("桌面应用未运行。请先启动「内网密码填充」，再点击图标。", "error");
    return;
  }
  if (status.unlocked !== true) {
    setStatus("保险库已锁定。请先在桌面应用中解锁，再点击图标。", "error");
    return;
  }

  let whitelist;
  try {
    whitelist = await rpc("checkWhitelist", { host });
  } catch (error) {
    setStatus(error && error.message ? error.message : "白名单查询失败。", "error");
    return;
  }
  if (whitelist.unlocked === false) {
    setStatus("保险库已锁定。请先在桌面应用中解锁，再点击图标。", "error");
    return;
  }
  if (whitelist.allowed !== true) {
    setStatus(`当前站点 ${host} 不在白名单中，未填充。`, "error");
    return;
  }

  let lookup;
  try {
    lookup = await rpc("lookupCredentials", { host });
  } catch (error) {
    setStatus(error && error.message ? error.message : "凭据查询失败。", "error");
    return;
  }
  if (lookup.type === "error" && lookup.code === "LOCKED") {
    setStatus("保险库已锁定。请先在桌面应用中解锁，再点击图标。", "error");
    return;
  }
  if (lookup.allowed !== true) {
    setStatus(`当前站点 ${host} 不在白名单中，未填充。`, "error");
    return;
  }

  const credentials = Array.isArray(lookup.credentials) ? lookup.credentials : [];
  if (!credentials.length) {
    setStatus("该白名单站点没有已保存的用户名和密码。", "error");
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
  setStatus(error && error.message ? error.message : "扩展查询失败。", "error");
});
