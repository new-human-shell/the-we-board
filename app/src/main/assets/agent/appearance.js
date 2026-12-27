// Set native colors before the WebView paints, including after a system theme change.
window.applySettingsTheme = function () {
  if (!window.SettingsHost?.appearance) return;
  const style = document.documentElement.style;
  for (const [name, value] of Object.entries(JSON.parse(SettingsHost.appearance()))) {
    style.setProperty(name, value);
  }
};
window.applySettingsTheme();
