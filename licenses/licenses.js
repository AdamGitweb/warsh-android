/* adds an "About, privacy, licences" link to Settings (app build only) */
(function () {
  var L = { ar: '\u062d\u0648\u0644 \u0627\u0644\u062a\u0637\u0628\u064a\u0642 \u0648\u0627\u0644\u062e\u0635\u0648\u0635\u064a\u0629 \u0648\u0627\u0644\u062a\u0631\u0627\u062e\u064a\u0635', en: 'About, privacy and licences', fr: '\u00c0 propos, confidentialit\u00e9, licences' };
  function add() {
    var a = document.getElementById('btn-close-settings'); if (!a) return;
    var l = (document.documentElement.lang || 'ar').slice(0, 2), txt = L[l] || L.en, d = document.getElementById('lic-row');
    if (d) { if (d.firstChild.textContent !== txt) d.firstChild.textContent = txt; return; }
    d = document.createElement('div'); d.id = 'lic-row'; d.className = 'top';
    var b = document.createElement('a'); b.className = 'button secondary wide'; b.href = 'licenses.html'; b.textContent = txt;
    d.appendChild(b); a.parentNode.insertBefore(d, a);
  }
  new MutationObserver(add).observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['lang'] }); add();
})();
