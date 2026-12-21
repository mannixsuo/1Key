/**
 * 页内图标 + 账号面板：在登录密码框旁挂填充入口，经 background 查库后在页面内填充。
 * UI 挂在 Shadow DOM 内，避免与页面 CSS 互相污染。
 */
import { createRoot, type Root } from "react-dom/client";
import { createShadowRootUi } from "wxt/utils/content-script-ui/shadow-root";
import { defineContentScript } from "wxt/utils/define-content-script";
import "@/assets/tailwind.css";
import InlineApp from "./InlineApp";

export default defineContentScript({
  matches: ["http://*/*", "https://*/*"],
  runAt: "document_idle",
  allFrames: true,
  cssInjectionMode: "ui",
  async main(ctx) {
    const ui = await createShadowRootUi<Root>(ctx, {
      name: "onekey-inline",
      position: "inline",
      anchor: "html",
      append: "last",
      onMount(container, _shadow, shadowHost) {
        const root = createRoot(container);
        root.render(<InlineApp shadowHost={shadowHost} />);
        return root;
      },
      onRemove(root) {
        root?.unmount();
      },
    });
    ui.mount();
  },
});
