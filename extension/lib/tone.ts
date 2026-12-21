/** 状态条 / 提示条的配色，popup 与行内面板共用。 */
export type Tone = "" | "error" | "ok";

const TONE_CLASSES: Record<Tone, string> = {
  "": "border-line-soft text-ink",
  error: "border-danger-line bg-danger-bg text-danger",
  ok: "border-ok-line bg-ok-bg text-ok",
};

export function statusTone(kind: Tone): string {
  return TONE_CLASSES[kind];
}

/** 提示条只分成功 / 失败两种。 */
export function toastTone(kind: Tone): string {
  return TONE_CLASSES[kind === "error" ? "error" : "ok"];
}
