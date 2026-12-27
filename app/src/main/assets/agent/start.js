(() => {
  'use strict';
  const host = window.SettingsHost;
  document.getElementById('agent-done').addEventListener('click', () => host.close());
  document.getElementById('agent-connect').addEventListener('click', () => Workshop.open());
  Workshop.refresh();
  Workshop.open();
})();
