/**
 * 工具栏弹窗：对当前标签页 host 查库 → 列表填充 / 复制 / CRUD。
 * 填充路径：注入 content-fill.js → 调用 globalThis.intranetPassFill。
 * 与 content-inline 共用同一桌面 RPC 契约；Chromium / Firefox 源文件保持同步。
 */
const ext = globalThis.browser ?? globalThis.chrome;

const HOST_NOT_FOUND_MSG =
    "未找到本机宿主。请打开桌面应用 → 完整设置 → 浏览器 → 注册，然后重启浏览器。";
const APP_UNAVAILABLE_MSG =
    "桌面应用未运行或已从托盘退出。请从托盘打开或重新启动。";
const VAULT_LOCKED_MSG = "保险库已锁定。请先在桌面应用中解锁，再点击图标。";

const hostEl = document.getElementById("host");
const statusEl = document.getElementById("status");
const toastEl = document.getElementById("toast");
const accountsEl = document.getElementById("accounts");
const actionsEl = document.getElementById("actions");
const addEl = document.getElementById("add");
const formEl = document.getElementById("form");
const formTitleEl = document.getElementById("form-title");
const formErrorEl = document.getElementById("form-error");
const fieldHostEl = document.getElementById("field-host");
const fieldTitleEl = document.getElementById("field-title");
const fieldUsernameEl = document.getElementById("field-username");
const fieldPasswordEl = document.getElementById("field-password");
const formSaveEl = document.getElementById("form-save");
const formCancelEl = document.getElementById("form-cancel");

let currentTab = null;
let currentHost = null;
let lastCredential = null;
let editingId = null;
let toastTimer = 0;
let vaultReady = false;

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

function setFormError(message) {
    if (!message) {
        formErrorEl.hidden = true;
        formErrorEl.textContent = "";
        return;
    }
    formErrorEl.hidden = false;
    formErrorEl.textContent = message;
}

/** 优先 Clipboard API；失败回退 execCommand（扩展 popup 在部分环境仍需要）。 */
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

function mapRpcFailure(response) {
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

/**
 * 经 background 热路径 RPC（loopback / 长连接 NM），避免 popup 每次 sendNativeMessage 冷启 JVM。
 */
async function rpc(type, extra) {
    let response;
    try {
        response = await ext.runtime.sendMessage({
            type: "ipass.rpc",
            rpcType: type,
            ...(extra || {}),
        });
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
    if (response.nativeUnavailable || (response.type === "error" && response.code === "APP_UNAVAILABLE")) {
        const failure = new Error(mapNativeError(response.message || HOST_NOT_FOUND_MSG));
        failure.nativeUnavailable = true;
        throw failure;
    }
    return response;
}

async function activeTab() {
    const tabs = await ext.tabs.query({active: true, currentWindow: true});
    return tabs && tabs[0] ? tabs[0] : null;
}

function hideForm() {
    editingId = null;
    formEl.hidden = true;
    setFormError("");
    fieldHostEl.value = "";
    fieldTitleEl.value = "";
    fieldUsernameEl.value = "";
    fieldPasswordEl.value = "";
}

function showForm(mode, credential) {
    editingId = mode === "edit" && credential ? credential.id : null;
    formTitleEl.textContent = mode === "edit" ? "编辑凭据" : "添加凭据";
    fieldHostEl.value = credential
        ? credential.host || currentHost || ""
        : currentHost || "";
    fieldTitleEl.value = credential ? credential.title || "" : "";
    fieldUsernameEl.value = credential ? credential.username || "" : "";
    fieldPasswordEl.value = credential ? credential.password || "" : "";
    setFormError("");
    formEl.hidden = false;
    fieldUsernameEl.focus();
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

        const actions = document.createElement("div");
        actions.className = "row-actions";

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

        const editBtn = document.createElement("button");
        editBtn.type = "button";
        editBtn.textContent = "编辑";
        editBtn.addEventListener("click", (event) => {
            event.preventDefault();
            event.stopPropagation();
            showForm("edit", credential);
        });

        const deleteBtn = document.createElement("button");
        deleteBtn.type = "button";
        deleteBtn.className = "danger";
        deleteBtn.textContent = "删除";
        deleteBtn.addEventListener("click", (event) => {
            event.preventDefault();
            event.stopPropagation();
            deleteCredential(credential);
        });

        actions.append(copyUser, copyPass, editBtn, deleteBtn);
        item.append(button, actions);
        accountsEl.append(item);
    });
    accountsEl.hidden = false;
}

function noMatchMessage(normalizedHost) {
    return `没有匹配 ${normalizedHost} 的凭据。可点击下方「添加凭据」。`;
}

/**
 * 查当前 host 凭据并渲染。autoFillSingle：仅一条匹配时自动填充（打开弹窗的默认路径）。
 */
async function loadCredentials(options) {
    const opts = options || {};
    hideForm();
    accountsEl.hidden = true;
    lastCredential = null;

    let lookup;
    try {
        lookup = await rpc("lookupCredentials", {host: currentHost});
    } catch (error) {
        setStatus(
            error && error.message ? mapNativeError(error.message) : "凭据查询失败。",
            "error",
        );
        return [];
    }
    if (lookup.code === "APP_UNAVAILABLE" || lookup.appRunning === false) {
        setStatus(APP_UNAVAILABLE_MSG, "error");
        vaultReady = false;
        actionsEl.hidden = true;
        return [];
    }
    if (lookup.type === "error" && lookup.code === "LOCKED") {
        setStatus(VAULT_LOCKED_MSG, "error");
        vaultReady = false;
        actionsEl.hidden = true;
        return [];
    }
    if (lookup.allowed === false) {
        setStatus(`当前站点 ${currentHost} 无法识别为有效 host，未填充。`, "error");
        return [];
    }

    const matchHost = lookup.normalizedHost || currentHost;
    const credentials = Array.isArray(lookup.credentials) ? lookup.credentials : [];
    renderAccounts(credentials);
    actionsEl.hidden = false;
    addEl.hidden = false;

    if (!credentials.length) {
        setStatus(noMatchMessage(matchHost), "error");
        return credentials;
    }

    setStatus(
        "已找到匹配账号。可复制或编辑。",
    );
    return credentials;
}

/** 弹窗内添加/编辑保存；editingId 区分 update vs add。 */
async function saveForm() {
    const host = fieldHostEl.value.trim();
    const title = fieldTitleEl.value.trim();
    const username = fieldUsernameEl.value.trim();
    const password = fieldPasswordEl.value;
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
    formSaveEl.disabled = true;
    try {
        const payload = {
            host,
            title: title || undefined,
            username,
            password,
        };
        const response = editingId
            ? await rpc("updateCredential", {...payload, id: editingId})
            : await rpc("addCredential", payload);
        if (response.type === "error" || response.ok === false) {
            setFormError(mapRpcFailure(response));
            if (response.code === "LOCKED") {
                setStatus(VAULT_LOCKED_MSG, "error");
                vaultReady = false;
                actionsEl.hidden = true;
            }
            return;
        }
        hideForm();
        showToast(editingId ? "已更新凭据" : "已添加凭据");
        await loadCredentials({autoFillSingle: false});
    } catch (error) {
        setFormError(error && error.message ? error.message : "保存失败。");
    } finally {
        formSaveEl.disabled = false;
    }
}

async function deleteCredential(credential) {
    const label = credential.username || credential.title || credential.host || "该凭据";
    const confirmed = window.confirm(`确定删除「${label}」？此操作不可撤销。`);
    if (!confirmed) return;
    try {
        const response = await rpc("deleteCredential", {id: credential.id});
        if (response.type === "error" || response.ok === false) {
            setStatus(mapRpcFailure(response), "error");
            return;
        }
        showToast("已删除凭据");
        if (lastCredential && lastCredential.id === credential.id) {
            lastCredential = null;
            // retryEl.hidden = true;
        }
        await loadCredentials({autoFillSingle: false});
    } catch (error) {
        setStatus(error && error.message ? error.message : "删除失败。", "error");
    }
}

/**
 * 弹窗打开主流程：解析当前 tab host → getStatus 门禁 → 查库（单条自动填充）。
 */
async function run() {
    accountsEl.hidden = true;
    actionsEl.hidden = true;
    hideForm();
    lastCredential = null;
    vaultReady = false;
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
    currentHost = host;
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

    vaultReady = true;
    await loadCredentials({autoFillSingle: true});
}

addEl.addEventListener("click", () => {
    if (!vaultReady) {
        setStatus(VAULT_LOCKED_MSG, "error");
        return;
    }
    showForm("add");
});

formSaveEl.addEventListener("click", () => {
    saveForm();
});

formCancelEl.addEventListener("click", () => {
    hideForm();
});

run().catch((error) => {
    setStatus(
        error && error.message ? mapNativeError(error.message) : "扩展查询失败。",
        "error",
    );
});
