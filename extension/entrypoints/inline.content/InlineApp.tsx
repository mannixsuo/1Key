import { useEffect, useRef, useState } from "react";
import { isVisible, loginPairs, type LoginPair } from "@/lib/fill";
import Panel, { type AnchorRect } from "./Panel";

/** 标记已挂图标的页面输入框。 */
const FIELD_ATTR = "data-ipass-inline";
const ICON_SIZE = 22;
const ICON_GAP = 4;

interface DecoratedField {
  id: number;
  field: HTMLInputElement;
  pair: LoginPair;
}

interface OpenPanel {
  /** 每次点击图标递增，使面板重新挂载并重新查询。 */
  session: number;
  fieldId: number;
  pair: LoginPair;
}

interface IconPosition extends AnchorRect {
  visible: boolean;
}

/**
 * 图标放在输入框外侧右边，避免盖住框内的显示密码 / 清除按钮；
 * 右侧放不下时退到输入框左边。
 */
function iconPosition(field: HTMLInputElement): IconPosition {
  const rect = field.getBoundingClientRect();
  const top = Math.max(0, rect.top);
  let left = Math.round(rect.right + ICON_GAP);
  if (left + ICON_SIZE > window.innerWidth - 2) {
    left = Math.round(rect.left - ICON_SIZE - ICON_GAP);
  }
  left = Math.max(0, left);
  return {
    top,
    left,
    bottom: top + ICON_SIZE,
    right: left + ICON_SIZE,
    visible: rect.width > 1 && rect.height > 1,
  };
}

function IconSvg() {
  return (
    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" width="14" height="14" aria-hidden="true">
      <rect width="16" height="16" rx="3" fill="#0d9488" />
      <path
        fill="#fff"
        d="M8 3.2a3 3 0 0 0-1.2 5.75V11h2.4V8.95A3 3 0 0 0 8 3.2zm0 1.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3z"
      />
    </svg>
  );
}

export default function InlineApp({ shadowHost }: { shadowHost: HTMLElement }) {
  const [fields, setFields] = useState<DecoratedField[]>([]);
  const [openPanel, setOpenPanel] = useState<OpenPanel | null>(null);
  const [, setLayoutTick] = useState(0);

  const decoratedRef = useRef(new Map<HTMLInputElement, DecoratedField>());
  const nextIdRef = useRef(1);
  const sessionRef = useRef(0);
  const panelOpenRef = useRef(false);
  const lastAnchorRef = useRef<AnchorRect | null>(null);
  panelOpenRef.current = openPanel !== null;

  useEffect(() => {
    const decorated = decoratedRef.current;
    let scanTimer: ReturnType<typeof setTimeout> | null = null;
    let repositionFrame = 0;

    function scanFields() {
      for (const [field] of decorated) {
        if (!field.isConnected || !isVisible(field)) {
          decorated.delete(field);
          field.removeAttribute(FIELD_ATTR);
        }
      }
      for (const pair of loginPairs()) {
        const field = pair.passwordInput;
        if (decorated.has(field)) continue;
        field.setAttribute(FIELD_ATTR, "field");
        decorated.set(field, { id: nextIdRef.current++, field, pair });
      }
      setFields([...decorated.values()]);
      setLayoutTick((tick) => tick + 1);
    }

    function scheduleScan() {
      if (scanTimer) clearTimeout(scanTimer);
      scanTimer = setTimeout(() => {
        scanTimer = null;
        scanFields();
      }, 120);
    }

    function scheduleReposition() {
      if (repositionFrame) cancelAnimationFrame(repositionFrame);
      repositionFrame = requestAnimationFrame(() => {
        repositionFrame = 0;
        setLayoutTick((tick) => tick + 1);
      });
    }

    function closePanel() {
      setOpenPanel(null);
    }

    function onDocumentClick(event: MouseEvent) {
      if (!panelOpenRef.current) return;
      if (event.composedPath().includes(shadowHost)) return;
      closePanel();
    }

    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") closePanel();
    }

    /** SPA 登录框晚注入时重扫；忽略我们自己 UI 宿主上的变更，防止死循环。 */
    const observer = new MutationObserver((mutations) => {
      for (const mutation of mutations) {
        if (mutation.type !== "childList" && mutation.type !== "attributes") continue;
        if (mutation.target === shadowHost || shadowHost.contains(mutation.target)) continue;
        scheduleScan();
        return;
      }
    });

    scanFields();
    observer.observe(document.documentElement, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ["style", "class", "type", "hidden", "disabled"],
    });
    window.addEventListener("scroll", scheduleReposition, true);
    window.addEventListener("resize", scheduleReposition);
    document.addEventListener("click", onDocumentClick, true);
    document.addEventListener("keydown", onKeyDown, true);

    return () => {
      observer.disconnect();
      if (scanTimer) clearTimeout(scanTimer);
      if (repositionFrame) cancelAnimationFrame(repositionFrame);
      window.removeEventListener("scroll", scheduleReposition, true);
      window.removeEventListener("resize", scheduleReposition);
      document.removeEventListener("click", onDocumentClick, true);
      document.removeEventListener("keydown", onKeyDown, true);
      for (const [field] of decorated) field.removeAttribute(FIELD_ATTR);
      decorated.clear();
    };
  }, [shadowHost]);

  const connected = fields.filter((entry) => entry.field.isConnected);
  const positions = new Map(connected.map((entry) => [entry.id, iconPosition(entry.field)]));
  // 输入框被页面移除后面板仍保留，停在最后一次的位置。
  const anchor = openPanel ? positions.get(openPanel.fieldId) ?? lastAnchorRef.current : null;
  lastAnchorRef.current = anchor;

  return (
    // 零尺寸固定层：不挡页面点击，图标 / 面板再单独接收指针事件。
    <div className="pointer-events-none fixed inset-0 z-[2147483646] size-0">
      {connected.map((entry) => {
        const position = positions.get(entry.id);
        if (!position) return null;
        return (
          <button
            key={entry.id}
            type="button"
            className="pointer-events-auto fixed z-[2147483646] inline-flex size-[22px] cursor-pointer items-center justify-center rounded-sm border border-[rgba(15,118,110,0.35)] bg-white p-[3px] leading-none shadow-[0_1px_2px_rgba(15,23,42,0.12)]"
            aria-label="1Key"
            title="1Key"
            style={{
              top: `${position.top}px`,
              left: `${position.left}px`,
              visibility: position.visible ? "visible" : "hidden",
            }}
            onMouseDown={(event) => {
              event.preventDefault();
              event.stopPropagation();
            }}
            onClick={(event) => {
              event.preventDefault();
              event.stopPropagation();
              sessionRef.current += 1;
              setOpenPanel({ session: sessionRef.current, fieldId: entry.id, pair: entry.pair });
            }}
          >
            <IconSvg />
          </button>
        );
      })}
      {openPanel && anchor && (
        <Panel
          key={openPanel.session}
          pair={openPanel.pair}
          anchor={anchor}
          onClose={() => setOpenPanel(null)}
        />
      )}
    </div>
  );
}
