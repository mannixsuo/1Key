(() => {
  const USERNAME_HINT = /(user(name)?|login|account|email|mail|工号|用户名?|账号|帐号|邮箱|账户)/i;
  const NOT_USERNAME_HINT = /(pass|pwd|otp|captcha|search|验证码|密码|确认)/i;
  const CONFIRM_HINT = /(confirm|repeat|retype|again|verify|confirmation|确认|重复)/i;

  function blobOf(element) {
    return [
      element.getAttribute("autocomplete") || "",
      element.name || "",
      element.id || "",
      element.placeholder || "",
      element.getAttribute("aria-label") || "",
      element.getAttribute("title") || "",
      labelText(element),
    ].join(" ");
  }

  function labelText(element) {
    const bits = [];
    if (element.id) {
      const escaped = cssEscape(element.id);
      document.querySelectorAll(`label[for="${escaped}"]`).forEach((label) => {
        bits.push(label.textContent || "");
      });
    }
    const wrapping = element.closest("label");
    if (wrapping) bits.push(wrapping.textContent || "");
    return bits.join(" ");
  }

  function cssEscape(value) {
    if (globalThis.CSS && typeof CSS.escape === "function") return CSS.escape(value);
    return String(value).replace(/"/g, '\\"');
  }

  function isVisible(element) {
    if (!element || element.disabled) return false;
    if (element.getAttribute("aria-hidden") === "true") return false;
    const style = globalThis.getComputedStyle(element);
    if (style.display === "none" || style.visibility === "hidden" || style.opacity === "0") {
      return false;
    }
    const rect = element.getBoundingClientRect();
    return rect.width > 1 && rect.height > 1;
  }

  function isConfirmOrNewPassword(element) {
    const autocomplete = (element.autocomplete || "").toLowerCase();
    if (autocomplete === "new-password") return true;
    return CONFIRM_HINT.test(blobOf(element));
  }

  function passwordFields() {
    const fields = [...document.querySelectorAll('input[type="password"]')].filter(isVisible);
    const current = fields.filter((field) => (field.autocomplete || "").toLowerCase() === "current-password");
    const usable = (current.length ? current : fields).filter((field) => !isConfirmOrNewPassword(field));
    return usable.length ? usable : fields.filter((field) => !isConfirmOrNewPassword(field));
  }

  function isUsernameCandidate(element) {
    if (!element || element.tagName !== "INPUT") return false;
    const type = (element.type || "text").toLowerCase();
    if (!["text", "email", "tel", "url", "search"].includes(type) && type !== "") return false;
    if (!isVisible(element)) return false;
    return true;
  }

  function usernameScore(input, passwordInput) {
    if (!isUsernameCandidate(input) || input === passwordInput) return -1;
    let score = 0;
    const autocomplete = (input.autocomplete || "").toLowerCase();
    if (autocomplete === "username" || autocomplete === "email") score += 80;
    if ((input.type || "").toLowerCase() === "email") score += 40;
    const blob = blobOf(input);
    if (USERNAME_HINT.test(blob)) score += 50;
    if (NOT_USERNAME_HINT.test(blob)) score -= 60;
    const relation = input.compareDocumentPosition(passwordInput);
    if (relation & Node.DOCUMENT_POSITION_FOLLOWING) score += 15;
    if (relation & Node.DOCUMENT_POSITION_PRECEDING) score -= 5;
    return score;
  }

  function nearbyInputs(passwordInput) {
    const form = passwordInput.form || passwordInput.closest("form");
    const scope = form || document;
    const inputs = [...scope.querySelectorAll("input")];
    if (form) return inputs;

    const all = [...document.querySelectorAll("input")];
    const index = all.indexOf(passwordInput);
    if (index < 0) return inputs;
    const start = Math.max(0, index - 8);
    return all.slice(start, index + 1);
  }

  function findUsername(passwordInput) {
    const ranked = nearbyInputs(passwordInput)
      .map((input) => ({ input, score: usernameScore(input, passwordInput) }))
      .filter((entry) => entry.score > 0)
      .sort((left, right) => right.score - left.score);
    if (ranked.length) return ranked[0].input;

    const fallback = nearbyInputs(passwordInput)
      .filter((input) => isUsernameCandidate(input) && input !== passwordInput)
      .filter((input) => {
        const relation = input.compareDocumentPosition(passwordInput);
        return Boolean(relation & Node.DOCUMENT_POSITION_FOLLOWING);
      });
    return fallback.length ? fallback[fallback.length - 1] : null;
  }

  function valueSetterFor(element) {
    const descriptors = [
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value"),
      Object.getOwnPropertyDescriptor(Object.getPrototypeOf(element), "value"),
    ];
    for (const descriptor of descriptors) {
      if (descriptor && typeof descriptor.set === "function") return descriptor.set;
    }
    return null;
  }

  function inputEventFor(value) {
    if (typeof InputEvent === "function") {
      return new InputEvent("input", {
        bubbles: true,
        composed: true,
        data: value,
        inputType: "insertReplacementText",
      });
    }
    return new Event("input", { bubbles: true, composed: true });
  }

  function blurEvent() {
    if (typeof FocusEvent === "function") {
      return new FocusEvent("blur", { bubbles: false, composed: true });
    }
    return new Event("blur", { bubbles: false, composed: true });
  }

  function emitBlur(element) {
    let received = false;
    const mark = () => {
      received = true;
    };
    element.addEventListener("blur", mark);
    element.blur();
    element.removeEventListener("blur", mark);
    if (!received) {
      element.dispatchEvent(blurEvent());
      element.dispatchEvent(
        typeof FocusEvent === "function"
          ? new FocusEvent("focusout", { bubbles: true, composed: true })
          : new Event("focusout", { bubbles: true, composed: true }),
      );
    }
  }

  function notifyFilled(element) {
    element.dispatchEvent(inputEventFor(element.value));
    element.dispatchEvent(new Event("change", { bubbles: true, composed: true }));
    emitBlur(element);
  }

  function setNativeValue(element, value) {
    const text = value == null ? "" : String(value);
    element.focus();
    const setter = valueSetterFor(element);
    if (setter) {
      setter.call(element, text);
    } else {
      element.value = text;
    }
    notifyFilled(element);
  }

  function fillLogin(username, password) {
    const passwords = passwordFields();
    if (!passwords.length) {
      return {
        ok: false,
        filledUsername: false,
        filledPassword: false,
        reason: "no-password-field",
      };
    }
    const passwordInput = passwords[0];
    const usernameInput = findUsername(passwordInput);
    let filledUsername = false;
    if (usernameInput && typeof username === "string") {
      setNativeValue(usernameInput, username);
      filledUsername = true;
    }
    if (typeof password === "string") {
      setNativeValue(passwordInput, password);
    }
    return {
      ok: true,
      filledUsername,
      filledPassword: true,
      reason: filledUsername ? "filled" : "password-only",
    };
  }

  globalThis.intranetPassFill = fillLogin;
})();
