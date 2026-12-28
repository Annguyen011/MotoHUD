// MotoHUD Editorial Web Flasher — Section 1 (Navigation + Hero)
(function () {
  const statusEl = document.getElementById("serial-status");
  const installBtn = document.getElementById("esp-install-btn");

  if (statusEl) {
    if ("serial" in navigator) {
      statusEl.textContent = "WEB SERIAL SẴN SÀNG · CHROME / EDGE";
      statusEl.classList.add("is-ok");
    } else {
      statusEl.textContent = "CHƯA CÓ WEB SERIAL · CẦN CHROME / EDGE";
      statusEl.classList.add("is-warn");
    }
  }

  // Prefer zero-CORS local manifest when served via scripts/web-flasher.sh
  if (location.hostname === "localhost" || location.hostname === "127.0.0.1") {
    fetch("manifest-local.json", { method: "HEAD" })
      .then((res) => {
        if (res.ok && installBtn) {
          installBtn.setAttribute("manifest", "manifest-local.json");
        }
      })
      .catch(() => {});
  }
})();
