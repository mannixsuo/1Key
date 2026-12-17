const HOST_NAME = "com.mmsuo.intranetpass";

function nextId() {
  return `stub-${Date.now()}`;
}

async function pingDesktop() {
  const request = { type: "ping", requestId: nextId() };
  try {
    const response = await chrome.runtime.sendNativeMessage(HOST_NAME, request);
    console.log("intranetpass ping", response);
    return response;
  } catch (error) {
    console.warn("intranetpass native messaging unavailable", error);
    return null;
  }
}

chrome.runtime.onInstalled.addListener(() => {
  pingDesktop();
});

chrome.action.onClicked.addListener(() => {
  pingDesktop();
});
