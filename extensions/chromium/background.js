// Fill never runs from the service worker on install, navigation, or page load.
// The toolbar popup is the only entry: it appears after the user clicks the icon.
chrome.runtime.onInstalled.addListener(() => {
  // Intentionally empty. Credential lookup happens only after a toolbar click.
});
