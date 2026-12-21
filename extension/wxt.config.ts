import tailwindcss from "@tailwindcss/vite";
import { defineConfig } from "wxt";

/** 固定 Chromium 扩展 ID gnknchkoacddibpoppnalfhlbnlbhaon，需与 Native Messaging 宿主的 allowed_origins 一致。 */
const CHROMIUM_PUBLIC_KEY =
  "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAuoPNxu0Ffxrb9JS9A6Bbm8dgC1J1pxWtSjPv+YoTwu8js73tJEGPKuy3d0e15cXYv3gEW973fAppL8uy+nNoxthj1+dParLHPa0CKFr28RkyfgDhjJw1BQojoAv8Kr7EHCHFGB1FP0E7lYB828JXtdPgm2ChtFEMUP6hgsyk0siiOjZLnmmamuyUJzJvUPYmSUuAzleEyhpTt4OZ7DdzvWqw/NNW9318P5z6+T/30cgeVfL6gvK0QJIBfYbUAb9cFkNHgqsmhbfLDXm2D99BuDgE5cJbMewrYIQ59zAVI5dURwvyy774OB7ucGp66Fopc16x+h7lOcOUeudFlRfobQIDAQAB";

/** Firefox 扩展 ID，需与 Native Messaging 宿主的 allowed_extensions 一致。 */
const GECKO_ID = "1key@mmsuo";

const ICONS = {
  16: "icons/icon16.png",
  32: "icons/icon32.png",
  48: "icons/icon48.png",
  128: "icons/icon128.png",
};

export default defineConfig({
  modules: ["@wxt-dev/module-react"],
  imports: false,
  vite: () => ({
    plugins: [tailwindcss()],
  }),
  manifestVersion: 3,
  manifest: ({ browser }) => ({
    name: "1Key",
    description:
      "在登录框旁点击图标，或使用工具栏，按当前站点 host 匹配凭据并填充或复制用户名和密码。凭据只向本机桌面应用查询。",
    permissions: ["nativeMessaging", "activeTab", "storage"],
    host_permissions: ["http://*/*", "https://*/*", "http://127.0.0.1/*"],
    action: {
      default_icon: ICONS,
    },
    icons: ICONS,
    ...(browser === "firefox"
      ? { browser_specific_settings: { gecko: { id: GECKO_ID, strict_min_version: "109.0" } } }
      : { key: CHROMIUM_PUBLIC_KEY }),
  }),
});
