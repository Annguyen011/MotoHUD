// MotoHUD Web Flasher — Web Serial check, GPIO filter & read-only 115200 baud Serial Monitor
(function () {
  // 1. Web Serial support indicator + localhost manifest auto-switch
  const supportEl = document.getElementById("serial-support");
  const installBtn = document.getElementById("esp-install-btn");
  if ("serial" in navigator) {
    supportEl.innerHTML = '<span class="badge-ok">✓ Trình duyệt hỗ trợ Web Serial</span>';
  } else {
    supportEl.innerHTML = '<span class="badge-warn">⚠ Cần Chrome / Edge / Opera trên máy tính</span>';
  }
  // When running via scripts/web-flasher.sh on localhost, use local zero-CORS manifest if available
  if (location.hostname === "localhost" || location.hostname === "127.0.0.1") {
    fetch("manifest-local.json", { method: "HEAD" })
      .then((r) => {
        if (r.ok && installBtn) installBtn.setAttribute("manifest", "manifest-local.json");
      })
      .catch(() => {});
  }

  // 2. Interactive GPIO table filter
  const tabBtns = document.querySelectorAll("#gpio-tabs .tab-btn");
  const rows = document.querySelectorAll("#gpio-table tbody tr");
  tabBtns.forEach((btn) => {
    btn.addEventListener("click", () => {
      tabBtns.forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      const f = btn.dataset.filter;
      rows.forEach((tr) => {
        tr.style.display = f === "all" || tr.dataset.cat === f ? "" : "none";
      });
    });
  });

  // 3. Built-in Read-Only Web Serial Monitor (115200 baud)
  const btnConn = document.getElementById("btn-serial-connect");
  const btnDisc = document.getElementById("btn-serial-disconnect");
  const btnClear = document.getElementById("btn-serial-clear");
  const stateEl = document.getElementById("serial-state");
  const logEl = document.getElementById("serial-log");

  let port = null;
  let reader = null;
  let keepReading = false;

  function appendLog(txt) {
    logEl.textContent += txt;
    if (logEl.textContent.length > 60000) {
      logEl.textContent = logEl.textContent.slice(-45000);
    }
    logEl.scrollTop = logEl.scrollHeight;
  }

  btnClear.addEventListener("click", () => {
    logEl.textContent = "";
  });

  btnConn.addEventListener("click", async () => {
    if (!("serial" in navigator)) {
      appendLog("\n[Lỗi] Trình duyệt không hỗ trợ Web Serial API.\n");
      return;
    }
    try {
      port = await navigator.serial.requestPort();
      await port.open({ baudRate: 115200 });
      keepReading = true;
      btnConn.disabled = true;
      btnDisc.disabled = false;
      stateEl.textContent = "Đã kết nối (115200 baud)";
      stateEl.style.color = "#34d399";
      appendLog("\n--- Đã mở cổng Serial 115200 baud ---\n");
      const decoder = new TextDecoderStream();
      const pipeDone = port.readable.pipeTo(decoder.writable);
      reader = decoder.readable.getReader();
      while (keepReading) {
        const { value, done } = await reader.read();
        if (done) break;
        if (value) appendLog(value);
      }
      await pipeDone.catch(() => {});
    } catch (err) {
      appendLog(`\n[Serial] ${err.message || err}\n`);
    } finally {
      btnConn.disabled = false;
      btnDisc.disabled = true;
      stateEl.textContent = "Đã ngắt kết nối";
      stateEl.style.color = "";
    }
  });

  btnDisc.addEventListener("click", async () => {
    keepReading = false;
    try {
      if (reader) { await reader.cancel(); reader = null; }
      if (port) { await port.close(); port = null; }
      appendLog("\n--- Đã đóng cổng Serial ---\n");
    } catch (err) {
      appendLog(`\n[Serial] ${err.message || err}\n`);
    }
  });
})();
