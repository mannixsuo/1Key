/**
 * 页面内填充核心（无 UI）：探测用户名/密码框、用原生 value setter 写入并派发 input/change/blur，
 * 以兼容受控 React/Vue 表单。
 */

export interface LoginPair {
  passwordInput: HTMLInputElement;
  usernameInput: HTMLInputElement | null;
}

export interface FillResult {
  ok: boolean;
  filledUsername: boolean;
  filledPassword: boolean;
  reason: "filled" | "password-only" | "no-password-field";
}

const USERNAME_HINT = /(user(name)?|login|account|email|mail|工号|用户名?|账号|帐号|邮箱|账户)/i;
const NOT_USERNAME_HINT = /(pass|pwd|otp|captcha|search|验证码|密码|确认)/i;
const CONFIRM_HINT = /(confirm|repeat|retype|again|verify|confirmation|确认|重复)/i;

function cssEscape(value: string): string {
  if (globalThis.CSS && typeof CSS.escape === "function") return CSS.escape(value);
  return String(value).replace(/"/g, '\\"');
}

function labelText(element: HTMLInputElement): string {
  const bits: string[] = [];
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

function blobOf(element: HTMLInputElement): string {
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

export function isVisible(element: HTMLInputElement | null): boolean {
  if (!element || element.disabled) return false;
  if (element.getAttribute("aria-hidden") === "true") return false;
  const style = globalThis.getComputedStyle(element);
  if (style.display === "none" || style.visibility === "hidden" || style.opacity === "0") {
    return false;
  }
  const rect = element.getBoundingClientRect();
  return rect.width > 1 && rect.height > 1;
}

function isConfirmOrNewPassword(element: HTMLInputElement): boolean {
  const autocomplete = (element.autocomplete || "").toLowerCase();
  if (autocomplete === "new-password") return true;
  return CONFIRM_HINT.test(blobOf(element));
}

/** All visible login password fields (excludes confirm / new-password). */
function allLoginPasswordFields(): HTMLInputElement[] {
  return [...document.querySelectorAll<HTMLInputElement>('input[type="password"]')]
    .filter(isVisible)
    .filter((field) => !isConfirmOrNewPassword(field));
}

function isUsernameCandidate(element: HTMLInputElement | null): element is HTMLInputElement {
  if (!element || element.tagName !== "INPUT") return false;
  const type = (element.type || "text").toLowerCase();
  if (!["text", "email", "tel", "url", "search"].includes(type) && type !== "") return false;
  return isVisible(element);
}

function usernameScore(input: HTMLInputElement, passwordInput: HTMLInputElement): number {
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

/**
 * 找用户名候选范围：优先同一 form；无 form 时向前最多 8 个 input，
 * 并在上一个 password 处截断，避免 SPA 晚注入的第二登录块抢走前一组用户名。
 */
function nearbyInputs(passwordInput: HTMLInputElement): HTMLInputElement[] {
  const form = passwordInput.form || passwordInput.closest("form");
  if (form) return [...form.querySelectorAll("input")];

  const all = [...document.querySelectorAll("input")];
  const index = all.indexOf(passwordInput);
  if (index < 0) return [];
  let start = Math.max(0, index - 8);
  for (let i = index - 1; i >= start; i -= 1) {
    if ((all[i]?.type || "").toLowerCase() === "password") {
      start = i + 1;
      break;
    }
  }
  return all.slice(start, index + 1);
}

function findUsername(passwordInput: HTMLInputElement): HTMLInputElement | null {
  const ranked = nearbyInputs(passwordInput)
    .map((input) => ({ input, score: usernameScore(input, passwordInput) }))
    .filter((entry) => entry.score > 0)
    .sort((left, right) => right.score - left.score);
  const best = ranked[0];
  if (best) return best.input;

  const fallback = nearbyInputs(passwordInput)
    .filter((input) => isUsernameCandidate(input) && input !== passwordInput)
    .filter((input) => {
      const relation = input.compareDocumentPosition(passwordInput);
      return Boolean(relation & Node.DOCUMENT_POSITION_FOLLOWING);
    });
  return fallback.at(-1) ?? null;
}

function valueSetterFor(element: HTMLInputElement): ((value: string) => void) | null {
  const descriptors = [
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value"),
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(element), "value"),
  ];
  for (const descriptor of descriptors) {
    if (descriptor && typeof descriptor.set === "function") return descriptor.set;
  }
  return null;
}

function inputEventFor(value: string): Event {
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

function focusEvent(type: "blur" | "focusout", bubbles: boolean): Event {
  if (typeof FocusEvent === "function") {
    return new FocusEvent(type, { bubbles, composed: true });
  }
  return new Event(type, { bubbles, composed: true });
}

function emitBlur(element: HTMLInputElement): void {
  let received = false;
  const mark = () => {
    received = true;
  };
  element.addEventListener("blur", mark);
  element.blur();
  element.removeEventListener("blur", mark);
  if (!received) {
    element.dispatchEvent(focusEvent("blur", false));
    element.dispatchEvent(focusEvent("focusout", true));
  }
}

function notifyFilled(element: HTMLInputElement): void {
  element.dispatchEvent(inputEventFor(element.value));
  element.dispatchEvent(new Event("change", { bubbles: true, composed: true }));
  emitBlur(element);
}

/**
 * 经原型 setter 写 value（绕过框架对 element.value 的劫持），再派发 input/change/blur。
 * 直接赋值往往无法触发受控组件更新。
 */
function setNativeValue(element: HTMLInputElement, value: string | null | undefined): void {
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

export function fillPair(
  usernameInput: HTMLInputElement | null,
  passwordInput: HTMLInputElement | null,
  username: string | undefined,
  password: string | undefined,
): FillResult {
  if (!passwordInput) {
    return {
      ok: false,
      filledUsername: false,
      filledPassword: false,
      reason: "no-password-field",
    };
  }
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

export function loginPairs(): LoginPair[] {
  return allLoginPasswordFields().map((passwordInput) => ({
    passwordInput,
    usernameInput: findUsername(passwordInput),
  }));
}
