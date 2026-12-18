(() => {
  const ext = globalThis.browser ?? globalThis.chrome;
  const ATTR = "data-ipass-inline";
  const ROOT_ID = "ipass-inline-root";

  const HOST_NOT_FOUND_MSG =
    "未找到本机宿主。请打开桌面应用 → 扩展 → 注册，然后重启浏览器。";
  const APP_UNAVAILABLE_MSG =
    "桌面应用未运行或已从托盘退出。请从托盘打开或重新启动。";
  const VAULT_LOCKED_MSG = "保险库已锁定。请先在桌面应用中解锁，再选择账号。";
  const LOOKUP_BUSY_MSG = "正在向本机桌面应用查询…";
  const PICK_ACCOUNT_MSG = "选择要填充的账号";
  const NO_HTTP_MSG = "当前页不是 http/https 内网站点，无法查询凭据。";

  /** @type {WeakMap<Element, {passwordInput: HTMLInputElement, usernameInput: HTMLInputElement|null}>} */
  const fieldPairs = new WeakMap();
  /** @type {Map<HTMLInputElement, HTMLButtonElement>} */
  const iconsByField = new Map();

  let panelOpenFor = null;
  let scanTimer = 0;
  let repositionTimer = 0;

  function ensureDetect() {
    return globalThis.intranetPassDetect || null;
  }

  function pageHost() {
    try {
      const parsed = new URL(location.href);
      if (parsed.protocol !== "http:" && parsed.protocol !== "https:") return null;
      const host = (parsed.hostname || "").toLowerCase().replace(/^\[|\]$/g, "");
      return host || null;
    } catch (error) {
      return null;
    }
  }

  function noMatchMessage(normalizedHost) {
    return `没有匹配 ${normalizedHost} 的凭据。请在桌面应用凭据页保存该 host（可粘贴完整登录 URL）。`;
  }

  function ensureRoot() {
    let root = document.getElementById(ROOT_ID);
    if (root) return root;
    root = document.createElement("div");
    root.id = ROOT_ID;
    root.setAttribute(ATTR, "root");
    Object.assign(root.style, {
      all: "initial",
      position: "fixed",
      inset: "0",
      width: "0",
      height: "0",
      zIndex: "2147483646",
      pointerEvents: "none",
    });
    (document.documentElement || document.body).appendChild(root);
    return root;
  }

  function iconSvg() {
    return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" width="14" height="14" aria-hidden="true"><rect width="16" height="16" rx="3" fill="#0d9488"/><path fill="#fff" d="M8 3.2a3 3 0 0 0-1.2 5.75V11h2.4V8.95A3 3 0 0 0 8 3.2zm0 1.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3z"/></svg>`;
  }

  function createIconButton(pair) {
    const button = document.createElement("button");
    button.type = "button";
    button.setAttribute(ATTR, "icon");
    button.setAttribute("aria-label", "内网密码填充");
    button.title = "内网密码填充";
    button.innerHTML = iconSvg();
    Object.assign(button.style, {
      all: "initial",
      position: "fixed",
      boxSizing: "border-box",
      width: "22px",
      height: "22px",
      padding: "3px",
      margin: "0",
      border: "1px solid rgba(15, 118, 110, 0.35)",
      borderRadius: "6px",
      background: "#ffffff",
      boxShadow: "0 1px 2px rgba(15, 23, 42, 0.12)",
      cursor: "pointer",
      display: "inline-flex",
      alignItems: "center",
      justifyContent: "center",
      zIndex: "2147483646",
      pointerEvents: "auto",
      lineHeight: "0",
    });
    button.addEventListener("mousedown", (event) => {
      event.preventDefault();
      event.stopPropagation();
    });
    button.addEventListener("click", (event) => {
      event.preventDefault();
      event.stopPropagation();
      openPanel(button, pair);
    });
    return button;
  }

  function positionIcon(button, field) {
    const rect = field.getBoundingClientRect();
    const size = 22;
    const top = Math.round(rect.top + (rect.height - size) / 2);
    const left = Math.round(rect.right - size - 4);
    button.style.top = `${Math.max(0, top)}px`;
    button.style.left = `${Math.max(0, left)}px`;
    button.style.visibility = rect.width > 1 && rect.height > 1 ? "visible" : "hidden";
  }

  function decorateField(field, pair) {
    if (!(field instanceof HTMLInputElement)) return;
    if (field.hasAttribute(ATTR)) return;
    field.setAttribute(ATTR, "field");
    fieldPairs.set(field, pair);
    const root = ensureRoot();
    const button = createIconButton(pair);
    root.appendChild(button);
    iconsByField.set(field, button);
    positionIcon(button, field);
  }

  function undecorateField(field) {
    const button = iconsByField.get(field);
    if (button) {
      button.remove();
      iconsByField.delete(field);
    }
    field.removeAttribute(ATTR);
  }

  function pruneIcons() {
    for (const [field, button] of [...iconsByField.entries()]) {
      if (!field.isConnected || !ensureDetect()?.isVisible(field)) {
        undecorateField(field);
        if (button) button.remove();
      }
    }
  }

  function scanFields() {
    const detect = ensureDetect();
    if (!detect) return;
    pruneIcons();
    const pairs = detect.loginPairs();
    for (const pair of pairs) {
      decorateField(pair.passwordInput, pair);
      if (pair.usernameInput) decorateField(pair.usernameInput, pair);
    }
    repositionIcons();
  }

  function repositionIcons() {
    for (const [field, button] of iconsByField.entries()) {
      if (!field.isConnected) continue;
      positionIcon(button, field);
    }
    if (panelOpenFor) positionPanel(panelOpenFor.anchor);
  }

  function scheduleScan() {
    if (scanTimer) clearTimeout(scanTimer);
    scanTimer = setTimeout(() => {
      scanTimer = 0;
      scanFields();
    }, 120);
  }

  function scheduleReposition() {
    if (repositionTimer) cancelAnimationFrame(repositionTimer);
    repositionTimer = requestAnimationFrame(() => {
      repositionTimer = 0;
      repositionIcons();
    });
  }

  function closePanel() {
    const existing = document.querySelector(`[${ATTR}="panel"]`);
    if (existing) existing.remove();
    panelOpenFor = null;
  }

  function stylePanel(panel) {
    Object.assign(panel.style, {
      all: "initial",
      position: "fixed",
      zIndex: "2147483647",
      pointerEvents: "auto",
      boxSizing: "border-box",
      width: "280px",
      maxWidth: "calc(100vw - 16px)",
      maxHeight: "min(360px, calc(100vh - 16px))",
      overflow: "auto",
      padding: "12px",
      borderRadius: "10px",
      border: "1px solid #d7deea",
      background: "#f6f8fb",
      color: "#1b2430",
      fontFamily: '"Segoe UI", "PingFang SC", "Noto Sans SC", sans-serif',
      fontSize: "13px",
      lineHeight: "1.45",
      boxShadow: "0 10px 28px rgba(15, 23, 42, 0.18)",
    });
  }

  function positionPanel(anchor) {
    const panel = document.querySelector(`[${ATTR}="panel"]`);
    if (!panel || !anchor) return;
    const rect = anchor.getBoundingClientRect();
    const panelRect = panel.getBoundingClientRect();
    let top = rect.bottom + 6;
    let left = rect.right - panelRect.width;
    if (left < 8) left = 8;
    if (left + panelRect.width > window.innerWidth - 8) {
      left = Math.max(8, window.innerWidth - panelRect.width - 8);
    }
    if (top + panelRect.height > window.innerHeight - 8) {
      top = Math.max(8, rect.top - panelRect.height - 6);
    }
    panel.style.top = `${Math.round(top)}px`;
    panel.style.left = `${Math.round(left)}px`;
  }

  function setPanelStatus(panel, message, kind) {
    const status = panel.querySelector(`[${ATTR}="status"]`);
    if (!status) return;
    status.textContent = message;
    status.style.borderColor = kind === "error" ? "#e3b4b4" : kind === "ok" ? "#b7d7c4" : "#d7deea";
    status.style.background = kind === "error" ? "#fff5f5" : kind === "ok" ? "#f3fbf6" : "#fff";
    status.style.color = kind === "error" ? "#8a1f1f" : kind === "ok" ? "#1d5a34" : "#1b2430";
  }

  async function copyText(text) {
    const value = text == null ? "" : String(text);
    if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
      try {
        await navigator.clipboard.writeText(value);
        return;
      } catch (_error) {
        // Fall through for http pages / denied clipboard permission.
      }
    }
    const area = document.createElement("textarea");
    area.value = value;
    area.setAttribute("readonly", "");
    area.style.cssText = "position:fixed;left:-9999px;top:0;";
    document.body.appendChild(area);
    area.focus();
    area.select();
    const ok = document.execCommand("copy");
    area.remove();
    if (!ok) throw new Error("copy-failed");
  }

  function showPanelToast(panel, message, kind) {
    let toast = panel.querySelector(`[${ATTR}="toast"]`);
    if (!toast) {
      toast = document.createElement("div");
      toast.setAttribute(ATTR, "toast");
      Object.assign(toast.style, {
        margin: "0 0 8px",
        padding: "6px 10px",
        borderRadius: "8px",
        border: "1px solid #b7d7c4",
        background: "#f3fbf6",
        color: "#1d5a34",
        fontSize: "12px",
        lineHeight: "1.4",
      });
      const status = panel.querySelector(`[${ATTR}="status"]`);
      if (status && status.nextSibling) {
        panel.insertBefore(toast, status.nextSibling);
      } else {
        panel.appendChild(toast);
      }
    }
    toast.style.borderColor = kind === "error" ? "#e3b4b4" : "#b7d7c4";
    toast.style.background = kind === "error" ? "#fff5f5" : "#f3fbf6";
    toast.style.color = kind === "error" ? "#8a1f1f" : "#1d5a34";
    toast.textContent = message;
    toast.hidden = false;
    if (toast._timer) clearTimeout(toast._timer);
    toast._timer = setTimeout(() => {
      toast.hidden = true;
      toast.textContent = "";
      toast._timer = 0;
    }, 1600);
  }

  async function copyCredentialField(panel, credential, field) {
    const isUser = field === "username";
    const value = isUser ? credential.username : credential.password;
    if (value == null || String(value) === "") {
      showPanelToast(panel, isUser ? "没有可复制的账号。" : "没有可复制的密码。", "error");
      return;
    }
    try {
      await copyText(value);
      showPanelToast(panel, isUser ? "已复制账号" : "已复制密码");
    } catch (_error) {
      showPanelToast(panel, "复制失败，请手动选择。", "error");
    }
  }

  function styleCopyButton(button) {
    Object.assign(button.style, {
      all: "unset",
      boxSizing: "border-box",
      flex: "1",
      border: "1px solid #c5d0e2",
      background: "#f6f8fb",
      borderRadius: "6px",
      padding: "5px 6px",
      fontFamily: "inherit",
      fontSize: "12px",
      cursor: "pointer",
      color: "#1b2430",
      textAlign: "center",
    });
  }

  function renderAccountList(panel, credentials, pair) {
    const list = panel.querySelector(`[${ATTR}="accounts"]`);
    if (!list) return;
    list.innerHTML = "";
    credentials.forEach((credential) => {
      const item = document.createElement("li");
      Object.assign(item.style, {
        margin: "0",
        padding: "0",
        listStyle: "none",
        border: "1px solid #c5d0e2",
        background: "#fff",
        borderRadius: "8px",
        overflow: "hidden",
      });
      const button = document.createElement("button");
      button.type = "button";
      Object.assign(button.style, {
        all: "unset",
        display: "block",
        width: "100%",
        boxSizing: "border-box",
        border: "0",
        background: "#fff",
        padding: "8px 10px",
        cursor: "pointer",
        fontFamily: "inherit",
        color: "inherit",
      });
      const title = document.createElement("span");
      Object.assign(title.style, {
        display: "block",
        fontSize: "13px",
        fontWeight: "600",
      });
      title.textContent = credential.title || credential.host || "已保存账号";
      const user = document.createElement("span");
      Object.assign(user.style, {
        display: "block",
        fontSize: "12px",
        color: "#4b5870",
      });
      user.textContent = credential.username || "(无用户名)";
      button.append(title, user);
      button.addEventListener("mouseenter", () => {
        button.style.background = "#f0f5fb";
      });
      button.addEventListener("mouseleave", () => {
        button.style.background = "#fff";
      });
      button.addEventListener("click", (event) => {
        event.preventDefault();
        event.stopPropagation();
        fillFromCredential(pair, credential, panel);
      });

      const actions = document.createElement("div");
      Object.assign(actions.style, {
        display: "flex",
        gap: "6px",
        padding: "0 8px 8px",
      });
      const copyUser = document.createElement("button");
      copyUser.type = "button";
      copyUser.textContent = "复制账号";
      styleCopyButton(copyUser);
      copyUser.addEventListener("click", (event) => {
        event.preventDefault();
        event.stopPropagation();
        copyCredentialField(panel, credential, "username");
      });
      const copyPass = document.createElement("button");
      copyPass.type = "button";
      copyPass.textContent = "复制密码";
      styleCopyButton(copyPass);
      copyPass.addEventListener("click", (event) => {
        event.preventDefault();
        event.stopPropagation();
        copyCredentialField(panel, credential, "password");
      });
      actions.append(copyUser, copyPass);

      item.append(button, actions);
      list.append(item);
    });
  }

  function describeFill(result) {
    if (!result || !result.ok) {
      if (result && result.reason === "no-password-field") {
        return { message: "当前页没有找到密码框，未填充。", kind: "error" };
      }
      return { message: "无法在当前页填充。", kind: "error" };
    }
    if (result.filledUsername) {
      return { message: "已填充用户名和密码。", kind: "ok" };
    }
    return { message: "已填充密码，但没有找到用户名框。", kind: "ok" };
  }

  function fillFromCredential(pair, credential, panel) {
    const detect = ensureDetect();
    if (!detect) {
      setPanelStatus(panel, "填充脚本未就绪。", "error");
      return;
    }
    const result = detect.fillPair(
      pair.usernameInput,
      pair.passwordInput,
      credential.username,
      credential.password,
    );
    const described = describeFill(result);
    setPanelStatus(panel, described.message, described.kind);
    if (result && result.ok) {
      setTimeout(closePanel, 450);
    }
  }

  async function lookupCredentials(host) {
    const response = await ext.runtime.sendMessage({
      type: "ipass.lookup",
      host,
    });
    if (ext.runtime.lastError) {
      throw new Error(HOST_NOT_FOUND_MSG);
    }
    return response;
  }

  async function openPanel(anchor, pair) {
    closePanel();
    const root = ensureRoot();
    const panel = document.createElement("div");
    panel.setAttribute(ATTR, "panel");
    panel.setAttribute("role", "dialog");
    panel.setAttribute("aria-label", "内网密码填充");
    stylePanel(panel);

    const heading = document.createElement("div");
    Object.assign(heading.style, {
      fontSize: "14px",
      fontWeight: "650",
      marginBottom: "6px",
    });
    heading.textContent = "内网密码填充";

    const hostLine = document.createElement("div");
    Object.assign(hostLine.style, {
      fontSize: "12px",
      color: "#4b5870",
      marginBottom: "8px",
      wordBreak: "break-all",
    });

    const status = document.createElement("div");
    status.setAttribute(ATTR, "status");
    Object.assign(status.style, {
      margin: "0 0 8px",
      padding: "8px 10px",
      borderRadius: "8px",
      background: "#fff",
      border: "1px solid #d7deea",
    });
    status.textContent = LOOKUP_BUSY_MSG;

    const list = document.createElement("ul");
    list.setAttribute(ATTR, "accounts");
    Object.assign(list.style, {
      listStyle: "none",
      margin: "0",
      padding: "0",
      display: "flex",
      flexDirection: "column",
      gap: "6px",
    });

    panel.append(heading, hostLine, status, list);
    root.appendChild(panel);
    panelOpenFor = { anchor, pair };
    positionPanel(anchor);

    const host = pageHost();
    if (!host) {
      hostLine.textContent = location.href;
      setPanelStatus(panel, NO_HTTP_MSG, "error");
      return;
    }
    hostLine.textContent = host;

    let response;
    try {
      response = await lookupCredentials(host);
    } catch (error) {
      setPanelStatus(
        panel,
        error && error.message ? error.message : HOST_NOT_FOUND_MSG,
        "error",
      );
      return;
    }

    if (!response || response.ok === false) {
      setPanelStatus(
        panel,
        (response && response.message) || HOST_NOT_FOUND_MSG,
        "error",
      );
      return;
    }

    const matchHost = response.normalizedHost || host;
    const credentials = Array.isArray(response.credentials) ? response.credentials : [];
    if (!credentials.length) {
      setPanelStatus(panel, noMatchMessage(matchHost), "error");
      return;
    }

    setPanelStatus(panel, PICK_ACCOUNT_MSG, "");
    renderAccountList(panel, credentials, pair);
    positionPanel(anchor);
  }

  function onDocumentClick(event) {
    const panel = document.querySelector(`[${ATTR}="panel"]`);
    if (!panel) return;
    const path = typeof event.composedPath === "function" ? event.composedPath() : [];
    if (path.includes(panel)) return;
    if (event.target && panel.contains(event.target)) return;
    if (event.target && event.target.closest?.(`[${ATTR}="icon"]`)) return;
    closePanel();
  }

  function onKeyDown(event) {
    if (event.key === "Escape") closePanel();
  }

  function observeDom() {
    const observer = new MutationObserver((mutations) => {
      for (const mutation of mutations) {
        if (mutation.type !== "childList" && mutation.type !== "attributes") continue;
        const target = mutation.target;
        if (target && target instanceof Element && target.closest?.(`#${ROOT_ID}`)) continue;
        scheduleScan();
        return;
      }
    });
    observer.observe(document.documentElement || document.body, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ["style", "class", "type", "hidden", "disabled"],
    });
  }

  function boot() {
    if (!document.documentElement) return;
    ensureRoot();
    scanFields();
    observeDom();
    window.addEventListener("scroll", scheduleReposition, true);
    window.addEventListener("resize", scheduleReposition);
    document.addEventListener("click", onDocumentClick, true);
    document.addEventListener("keydown", onKeyDown, true);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", boot, { once: true });
  } else {
    boot();
  }
})();
