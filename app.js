(function () {
  const TELEGRAM_USERNAME = "Blackmoney54";
  let currentLang = localStorage.getItem("vsrootspace_lang") || "bn";
  let currentFilter = "all";
  let detectedUsbSummary = "";
  let tutStep = 0;
  let tutTimer = null;

  const elements = {
    langButtons: document.querySelectorAll(".lang-btn"),
    tutTabs: document.querySelectorAll(".tut-tab"),
    tutPlayBtn: document.getElementById("tutPlayBtn"),
    tutPlayLabel: document.getElementById("tutPlayLabel"),
    tutPrevBtn: document.getElementById("tutPrevBtn"),
    tutNextBtn: document.getElementById("tutNextBtn"),
    tutStageBadge: document.getElementById("tutStageBadge"),
    tutStageTitle: document.getElementById("tutStageTitle"),
    tutVisualBox: document.getElementById("tutVisualBox"),
    tutStageDesc: document.getElementById("tutStageDesc"),
    brandSearch: document.getElementById("brandSearch"),
    filterPills: document.querySelectorAll(".pill"),
    brandsGrid: document.getElementById("brandsGrid"),
    detectUsbBtn: document.getElementById("detectUsbBtn"),
    usbStatusText: document.getElementById("usbStatusText"),
    brandInput: document.getElementById("brandInput"),
    modelInput: document.getElementById("modelInput"),
    buildInput: document.getElementById("buildInput"),
    androidInput: document.getElementById("androidInput"),
    setupInput: document.getElementById("setupInput"),
    serviceInput: document.getElementById("serviceInput"),
    oemInput: document.getElementById("oemInput"),
    notesInput: document.getElementById("notesInput"),
    messagePreview: document.getElementById("messagePreview"),
    sendTelegramBtn: document.getElementById("sendTelegramBtn"),
    copyReportBtn: document.getElementById("copyReportBtn"),
    copyFeedback: document.getElementById("copyFeedback")
  };

  function t(key) {
    const pack = window.TRANSLATIONS[currentLang] || window.TRANSLATIONS.bn;
    return pack[key] || window.TRANSLATIONS.en[key] || key;
  }

  function applyLanguage(lang) {
    if (!window.TRANSLATIONS[lang]) return;
    currentLang = lang;
    localStorage.setItem("vsrootspace_lang", lang);

    document.documentElement.lang = lang;
    document.documentElement.dir = lang === "ar" ? "rtl" : "ltr";

    elements.langButtons.forEach((btn) => {
      btn.classList.toggle("active", btn.dataset.lang === lang);
    });

    document.querySelectorAll("[data-i18n]").forEach((node) => {
      const key = node.getAttribute("data-i18n");
      node.textContent = t(key);
    });

    elements.brandSearch.placeholder = t("searchPlaceholder");
    elements.modelInput.placeholder = t("placeholderModel");
    elements.buildInput.placeholder = t("placeholderBuild");
    elements.notesInput.placeholder = t("placeholderNotes");

    if (!detectedUsbSummary) {
      elements.usbStatusText.textContent = t("webUsbHint");
    }

    renderTutorial();
    renderBrands();
    updatePreview();
  }

  function renderTutorial() {
    const steps = (window.TUTORIAL_VISUALS && window.TUTORIAL_VISUALS[currentLang]) || window.TUTORIAL_VISUALS.en;
    const item = steps[tutStep] || steps[0];
    elements.tutTabs.forEach((tab, idx) => {
      const active = idx === tutStep;
      tab.classList.toggle("active", active);
      tab.setAttribute("aria-selected", active ? "true" : "false");
    });
    if (elements.tutStageBadge) elements.tutStageBadge.textContent = item.badge;
    if (elements.tutStageTitle) elements.tutStageTitle.textContent = item.title;
    if (elements.tutVisualBox) elements.tutVisualBox.innerHTML = item.html;
    if (elements.tutStageDesc) elements.tutStageDesc.textContent = item.desc;
    if (elements.tutPlayLabel) elements.tutPlayLabel.textContent = tutTimer ? t("tutPause") : t("tutPlay");
  }

  function toggleAutoPlay() {
    if (tutTimer) {
      clearInterval(tutTimer);
      tutTimer = null;
      renderTutorial();
      return;
    }
    tutTimer = setInterval(() => {
      tutStep = (tutStep + 1) % 4;
      renderTutorial();
    }, 3500);
    renderTutorial();
  }

  function getBadgeClass(category) {
    if (category === "supported") return "badge badge-green";
    if (category === "conditional") return "badge badge-amber";
    return "badge badge-red";
  }

  function renderBrands() {
    const query = (elements.brandSearch.value || "").trim().toLowerCase();
    const list = window.BRAND_CATALOG.filter((item) => {
      const matchesFilter = currentFilter === "all" || item.category === currentFilter;
      if (!matchesFilter) return false;
      if (!query) return true;
      const haystack = [
        item.name,
        item.mode,
        item.tags.join(" "),
        item.desc[currentLang],
        item.note[currentLang]
      ]
        .join(" ")
        .toLowerCase();
      return haystack.includes(query);
    });

    if (list.length === 0) {
      elements.brandsGrid.innerHTML = `<div class="empty-state">${escapeHtml(t("noBrandResult"))}</div>`;
      return;
    }

    elements.brandsGrid.innerHTML = list
      .map(
        (item) => `
      <article class="brand-card">
        <div class="brand-card-top">
          <h3>${escapeHtml(item.name)}</h3>
          <span class="${getBadgeClass(item.category)}">${escapeHtml(item.badge[currentLang] || item.badge.en)}</span>
        </div>
        <div class="brand-mode">${escapeHtml(item.mode)}</div>
        <p>${escapeHtml(item.desc[currentLang] || item.desc.en)}</p>
        <div class="brand-note">${escapeHtml(item.note[currentLang] || item.note.en)}</div>
      </article>`
      )
      .join("");
  }

  function escapeHtml(str) {
    return String(str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function buildReportText() {
    const brand = elements.brandInput.value || "[Not selected]";
    const model = elements.modelInput.value.trim() || "[Not provided]";
    const build = elements.buildInput.value.trim() || "[Not provided]";
    const android = elements.androidInput.value || "[Not selected]";
    const setup = elements.setupInput.value || "[Not selected]";
    const service = elements.serviceInput.value || "[Not selected]";
    const oem = elements.oemInput.value || "[Not selected]";
    const notes = elements.notesInput.value.trim();

    const lines = [
      "=== VS ROOT SPACE — Root Check Request ===",
      `Brand: ${brand}`,
      `Model: ${model}`,
      `Build Number: ${build}`,
      `Android Version: ${android}`,
      `Equipment: ${setup}`,
      `Service Needed: ${service}`,
      `OEM / USB Debugging: ${oem}`
    ];

    if (detectedUsbSummary) {
      lines.push(`USB Hardware ID: ${detectedUsbSummary}`);
    }
    if (notes) {
      lines.push(`Notes: ${notes}`);
    }

    lines.push("==================================");
    lines.push("Please check if bootloader unlock & stock boot.img support exist for this exact build.");
    return lines.join("\n");
  }

  function updatePreview() {
    const text = buildReportText();
    elements.messagePreview.textContent = text;
    elements.sendTelegramBtn.href = `https://t.me/${TELEGRAM_USERNAME}?text=${encodeURIComponent(text)}`;
  }

  async function detectUsbDevice() {
    if (!window.isSecureContext) {
      elements.usbStatusText.textContent = t("usbNotSecure");
      return;
    }
    if (!("usb" in navigator)) {
      elements.usbStatusText.textContent = t("usbUnsupported");
      return;
    }

    try {
      const device = await navigator.usb.requestDevice({
        filters: [
          { classCode: 0xff, subclassCode: 0x42, protocolCode: 0x01 },
          { classCode: 0xff, subclassCode: 0x42, protocolCode: 0x03 },
          { vendorId: 0x0e8d },
          { vendorId: 0x18d1 },
          { vendorId: 0x2717 },
          { vendorId: 0x04e8 },
          { vendorId: 0x2a70 },
          { vendorId: 0x22b8 }
        ]
      });

      const vid = "0x" + device.vendorId.toString(16).padStart(4, "0").toUpperCase();
      const pid = "0x" + device.productId.toString(16).padStart(4, "0").toUpperCase();
      const label = [device.manufacturerName, device.productName].filter(Boolean).join(" ") || "Android USB";
      detectedUsbSummary = `${label} (VID:${vid} PID:${pid})`;
      elements.usbStatusText.textContent = `${t("usbFoundPrefix")} ${detectedUsbSummary}`;

      if (!elements.modelInput.value.trim() && device.productName) {
        elements.modelInput.value = device.productName;
      }
      if (!elements.brandInput.value) {
        const lower = label.toLowerCase();
        if (lower.includes("infinix")) elements.brandInput.value = "Infinix";
        else if (lower.includes("tecno")) elements.brandInput.value = "Tecno";
        else if (lower.includes("google") || lower.includes("pixel")) elements.brandInput.value = "Google Pixel";
        else if (lower.includes("xiaomi") || lower.includes("redmi") || lower.includes("poco")) elements.brandInput.value = "Xiaomi / Redmi / Poco";
        else if (lower.includes("samsung")) elements.brandInput.value = "Samsung";
        else if (lower.includes("oneplus")) elements.brandInput.value = "OnePlus";
        else if (lower.includes("motorola")) elements.brandInput.value = "Motorola";
      }

      updatePreview();
    } catch (_err) {
      elements.usbStatusText.textContent = t("usbCancelled");
    }
  }

  async function copySummary() {
    const text = buildReportText();
    try {
      await navigator.clipboard.writeText(text);
      elements.copyFeedback.textContent = t("copiedMsg");
    } catch (_err) {
      elements.copyFeedback.textContent = t("copyFailMsg");
    }
    setTimeout(() => {
      elements.copyFeedback.textContent = "";
    }, 4500);
  }

  elements.langButtons.forEach((btn) => {
    btn.addEventListener("click", () => applyLanguage(btn.dataset.lang));
  });

  elements.brandSearch.addEventListener("input", renderBrands);

  elements.filterPills.forEach((pill) => {
    pill.addEventListener("click", () => {
      currentFilter = pill.dataset.filter;
      elements.filterPills.forEach((p) => p.classList.toggle("active", p === pill));
      renderBrands();
    });
  });

  [
    elements.brandInput,
    elements.modelInput,
    elements.buildInput,
    elements.androidInput,
    elements.setupInput,
    elements.serviceInput,
    elements.oemInput,
    elements.notesInput
  ].forEach((field) => {
    field.addEventListener("input", updatePreview);
    field.addEventListener("change", updatePreview);
  });

  elements.detectUsbBtn.addEventListener("click", detectUsbDevice);
  elements.copyReportBtn.addEventListener("click", copySummary);

  elements.tutTabs.forEach((tab) => {
    tab.addEventListener("click", () => {
      if (tutTimer) toggleAutoPlay();
      tutStep = Number(tab.dataset.step) || 0;
      renderTutorial();
    });
  });
  if (elements.tutPrevBtn) {
    elements.tutPrevBtn.addEventListener("click", () => {
      if (tutTimer) toggleAutoPlay();
      tutStep = (tutStep + 3) % 4;
      renderTutorial();
    });
  }
  if (elements.tutNextBtn) {
    elements.tutNextBtn.addEventListener("click", () => {
      if (tutTimer) toggleAutoPlay();
      tutStep = (tutStep + 1) % 4;
      renderTutorial();
    });
  }
  if (elements.tutPlayBtn) {
    elements.tutPlayBtn.addEventListener("click", toggleAutoPlay);
  }

  applyLanguage(currentLang);
})();
