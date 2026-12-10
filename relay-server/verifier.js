// Automated compatibility classifier for Android devices connected via ADB or Fastboot

function classifyDevice(info = {}) {
  const brand = String(info.brand || "").trim().toLowerCase();
  const manufacturer = String(info.manufacturer || "").trim().toLowerCase();
  const model = String(info.model || "").trim();
  const device = String(info.device || "").trim();
  const buildId = String(info.buildId || "").trim();
  const androidVer = String(info.androidVersion || "").trim();
  const hardware = String(info.hardware || info.platform || "").trim().toLowerCase();
  const locked = String(info.bootloaderLocked ?? "").trim().toLowerCase();
  const unlockedVar = String(info.fastbootUnlocked ?? "").trim().toLowerCase();
  const isUnlocked = locked === "0" || unlockedVar === "yes" || unlockedVar === "true";
  const hasInitBoot = Boolean(info.hasInitBoot);
  const slotSuffix = String(info.slotSuffix || info.currentSlot || "").trim();

  const b = `${brand} ${manufacturer}`.trim();
  const isMtk = /^mt\d+|mediatek/.test(hardware);
  const isQcom = /^qcom|msm|sdm|sm\d+|lahaina|taro|kalama|pineapple/.test(hardware);

  const bootTarget = hasInitBoot
    ? `init_boot${slotSuffix}`
    : `boot${slotSuffix}`;

  let verdict = "NEEDS_MANUAL_CHECK";
  let mode = "Fastboot / Verification Needed";
  let headlineBn = "অটো-যাচাই সম্পন্ন — অ্যাডমিন ম্যানুয়ালি ফার্মওয়্যার চেক করছেন";
  let headlineEn = "Auto-scan complete — Manual firmware check recommended";
  let detailsBn = [];
  let detailsEn = [];
  let nextActions = [];

  if (isUnlocked) {
    verdict = "MOBILE_OTG_READY";
    mode = `Fastboot Direct Flash (${bootTarget})`;
    headlineBn = "বুটলোডার আগে থেকেই আনলক আছে! Mobile-to-Mobile OTG থেকেই রুট করা যাবে।";
    headlineEn = "Bootloader is already unlocked! Ready for Mobile-to-Mobile OTG root.";
    detailsBn.push(`টার্গেট পার্টিশন: ${bootTarget}`);
    detailsEn.push(`Target partition: ${bootTarget}`);
    if (buildId) {
      detailsBn.push(`স্টক ফাইল ম্যাচ করতে Build Number (${buildId}) থেকে boot/init_boot বের করতে হবে।`);
      detailsEn.push(`Extract matching stock image for build ${buildId} and patch with Magisk.`);
    }
    nextActions = ["REBOOT_FASTBOOT", "FLASH_VBMETA", "FLASH_BOOT", "REBOOT_SYSTEM", "INSTALL_MAGISK"];
  } else if (b.includes("google") || b.includes("pixel")) {
    verdict = "MOBILE_OTG_READY";
    mode = `Fastboot Unlock + Magisk (${bootTarget})`;
    headlineBn = "Google Pixel — Mobile-to-Mobile OTG দিয়েই ফুল আনলক ও রুট সম্ভব (ক্যারিয়ার লকড না হলে)।";
    headlineEn = "Google Pixel — Full Mobile-to-Mobile unlock & Magisk root supported (non-carrier units).";
    detailsBn.push("অফিশিয়াল Factory/OTA ইমেজ অনলাইনে সহজেই পাওয়া যায়।");
    detailsEn.push("Official Factory/OTA images are publicly available.");
    nextActions = ["REBOOT_FASTBOOT", "UNLOCK_BOOTLOADER", "FLASH_BOOT", "REBOOT_SYSTEM", "INSTALL_MAGISK"];
  } else if (b.includes("oneplus") || b.includes("nothing")) {
    verdict = "MOBILE_OTG_READY";
    mode = `Fastboot Unlock + Magisk (${bootTarget})`;
    headlineBn = "OnePlus / Nothing — গ্লোবাল মডেলে Mobile-to-Mobile OTG থেকে আনলক ও রুট সম্ভব।";
    headlineEn = "OnePlus / Nothing — Mobile-to-Mobile Fastboot unlock & root supported on global units.";
    nextActions = ["REBOOT_FASTBOOT", "UNLOCK_BOOTLOADER", "FLASH_VBMETA", "FLASH_BOOT", "REBOOT_SYSTEM", "INSTALL_MAGISK"];
  } else if (b.includes("motorola")) {
    verdict = "MOBILE_OTG_READY";
    mode = "Motorola Fastboot Unlock Key + Magisk";
    headlineBn = "Motorola — অফিশিয়াল Unlock Data নিয়ে কোড বসিয়ে Mobile-to-Mobile করা যায়।";
    headlineEn = "Motorola — Supported via official unlock key + Fastboot flash.";
    nextActions = ["REBOOT_FASTBOOT", "FASTBOOT_GET_UNLOCK_DATA", "UNLOCK_BOOTLOADER", "FLASH_BOOT", "REBOOT_SYSTEM"];
  } else if (b.includes("samsung")) {
    verdict = "NEEDS_PC";
    mode = "Samsung Odin Download Mode (PC Required)";
    headlineBn = "Samsung ফোনে Fastboot নেই — রুট করার জন্য Windows PC (Odin) লাগবে।";
    headlineEn = "Samsung devices lack standard Fastboot — Windows PC with Odin is required.";
    detailsBn.push("দ্রষ্টব্য: US/Verizon মডেলে OEM Unlock থাকে না; রুট করলে Knox 0x1 ট্রিপ হয়।");
    detailsEn.push("Note: US carrier units lack OEM Unlock; rooting permanently trips Knox (0x1).");
  } else if (b.includes("xiaomi") || b.includes("redmi") || b.includes("poco")) {
    verdict = "NEEDS_PC";
    mode = "Xiaomi Mi Unlock Tool (PC Required First)";
    headlineBn = "Xiaomi/Redmi/Poco-র বুটলোডার আনলক করতে প্রথমে Windows PC-তে Mi Unlock Tool লাগবে।";
    headlineEn = "Locked Xiaomi/Redmi/Poco devices require Mi Unlock on Windows PC first.";
    detailsBn.push("বুটলোডার একবার আনলক হয়ে গেলে Mobile-to-Mobile থেকেই Magisk ফ্ল্যাশ করা যাবে।");
    detailsEn.push("Once bootloader is unlocked, Magisk flashing works via Mobile-to-Mobile OTG.");
  } else if (b.includes("infinix") || b.includes("tecno") || b.includes("itel")) {
    verdict = "MOBILE_OTG_READY";
    mode = isMtk ? `Transsion MTK (${hardware}) — Fastboot / BROM Check` : "Transsion Fastboot + Build Match";
    headlineBn = "Infinix / Tecno / Itel — অনেক মডেলে Mobile-to-Mobile Fastboot আনলক হয় (তবে Build Number অনুযায়ী ফাইল যাচাই জরুরি)।";
    headlineEn = "Infinix / Tecno / Itel — Fastboot unlock works on many models; exact Build Number firmware match required.";
    detailsBn.push("যদি Fastboot আনলক ব্লকড থাকে বা অনলাইনে ROM না পাওয়া যায়, তখন PC-তে MTK Client/BROM লাগতে পারে।");
    detailsEn.push("If Fastboot unlock is disabled or stock boot image is unavailable online, PC MTK BROM may be needed.");
    nextActions = ["REBOOT_FASTBOOT", "UNLOCK_BOOTLOADER", "FLASH_VBMETA", "FLASH_BOOT", "REBOOT_SYSTEM", "INSTALL_MAGISK"];
  } else if (b.includes("oppo") || b.includes("vivo") || b.includes("iqoo") || b.includes("realme") || b.includes("huawei") || b.includes("honor")) {
    verdict = "BLOCKED_OR_CHECK";
    mode = "Manufacturer Bootloader Locked";
    headlineBn = "এই ব্র্যান্ডের অধিকাংশ মডেলে কোম্পানি থেকে বুটলোডার আনলক বন্ধ থাকে — আগে বিশেষভাবে চেক করতে হবে।";
    headlineEn = "Most models from this brand block bootloader unlocking at the factory — verify carefully.";
  }

  return {
    verdict,
    mode,
    chipsetClass: isMtk ? "MediaTek" : isQcom ? "Qualcomm Snapdragon" : hardware || "Unknown",
    targetPartition: bootTarget,
    isBootloaderUnlocked: isUnlocked,
    headlineBn,
    headlineEn,
    detailsBn,
    detailsEn,
    nextActions,
    summaryForAi: [
      `Brand/Manufacturer: ${info.brand || "?"} / ${info.manufacturer || "?"}`,
      `Model / Codename: ${model || "?"} (${device || "?"})`,
      `Build Number: ${buildId || "?"}`,
      `Android: ${androidVer || "?"} | SDK: ${info.sdk || "?"}`,
      `Hardware/Platform: ${info.hardware || "?"} / ${info.platform || "?"}`,
      `Bootloader Locked prop: ${info.bootloaderLocked ?? "?"} | Fastboot unlocked: ${info.fastbootUnlocked ?? "?"}`,
      `Slot: ${slotSuffix || "single (non-A/B)"} | init_boot: ${hasInitBoot ? "YES" : "NO"} | Target: ${bootTarget}`,
      `Auto Verdict: ${verdict} (${mode})`
    ].join("\n")
  };
}

module.exports = { classifyDevice };
