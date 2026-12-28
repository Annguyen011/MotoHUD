// MotoHUD Web Flasher — Logic cơ bản: kiểm tra Web Serial, lọc bảng GPIO & Serial Monitor 115200 baud
(function () {
  const statusEl = document.getElementById("serial-status");
  const installBtn = document.getElementById("esp-install-btn");

  if (statusEl) {
    statusEl.textContent = "serial" in navigator
      ? "Hỗ trợ Web Serial (sẵn sàng nạp)"
      : "Chưa hỗ trợ Web Serial (hãy mở bằng Chrome hoặc Edge trên máy tính)";
  }

  // Khi chạy cục bộ bằng scripts/web-flasher.sh, tự chuyển sang manifest-local.json để tránh CORS
  if (location.hostname === "localhost" || location.hostname === "127.0.0.1") {
    fetch("manifest-local.json", { method: "HEAD" })
      .then((res) => {
        if (res.ok && installBtn) installBtn.setAttribute("manifest", "manifest-local.json");
      })
      .catch(() => {});
  }

  // Lọc bảng chân nối GPIO
  const filterBtns = document.querySelectorAll(".filter-btn");
  const rows = document.querySelectorAll("#gpio-table tbody tr");
  filterBtns.forEach((btn) => {
    btn.addEventListener("click", () => {
      filterBtns.forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      const cat = btn.dataset.filter;
      rows.forEach((tr) => {
        tr.style.display = cat === "all" || tr.dataset.cat === cat ? "" : "none";
      });
    });
  });

  // Serial Monitor 115200 baud (chỉ đọc)
  const btnConn = document.getElementById("btn-serial-connect");
  const btnDisc = document.getElementById("btn-serial-disconnect");
  const btnClear = document.getElementById("btn-serial-clear");
  const stateEl = document.getElementById("serial-state");
  const logEl = document.getElementById("serial-log");

  let port = null;
  let reader = null;
  let reading = false;

  function addLog(text) {
    logEl.textContent += text;
    if (logEl.textContent.length > 60000) {
      logEl.textContent = logEl.textContent.slice(-45000);
    }
    logEl.scrollTop = logEl.scrollHeight;
  }

  if (btnClear) {
    btnClear.addEventListener("click", () => { logEl.textContent = ""; });
  }

  if (btnConn) {
    btnConn.addEventListener("click", async () => {
      if (!("serial" in navigator)) {
        addLog("\n[Lỗi] Trình duyệt không hỗ trợ Web Serial.\n");
        return;
      }
      try {
        port = await navigator.serial.requestPort();
        await port.open({ baudRate: 115200 });
        reading = true;
        btnConn.disabled = true;
        btnDisc.disabled = false;
        stateEl.textContent = "Đã kết nối (115200 baud)";
        addLog("\n--- Đã mở cổng Serial 115200 baud ---\n");
        const decoder = new TextDecoderStream();
        const donePipe = port.readable.pipeTo(decoder.writable);
        reader = decoder.readable.getReader();
        while (reading) {
          const { value, done } = await reader.read();
          if (done) break;
          if (value) addLog(value);
        }
        await donePipe.catch(() => {});
      } catch (err) {
        addLog("\n[Serial] " + (err.message || err) + "\n");
      } finally {
        btnConn.disabled = false;
        btnDisc.disabled = true;
        stateEl.textContent = "Chưa kết nối";
      }
    });
  }

  if (btnDisc) {
    btnDisc.addEventListener("click", async () => {
      reading = false;
      try {
        if (reader) { await reader.cancel(); reader = null; }
        if (port) { await port.close(); port = null; }
        addLog("\n--- Đã đóng cổng Serial ---\n");
      } catch (err) {
        addLog("\n[Serial] " + (err.message || err) + "\n");
      }
    });
  }
})();
