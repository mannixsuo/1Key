// Fill never runs from the background page on install, navigation, or page load.
// The toolbar popup is the only entry: it appears after the user clicks the icon.
browser.runtime.onInstalled.addListener(() => {
  // Intentionally empty. Credential lookup happens only after a toolbar click.
});
