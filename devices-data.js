window.BRAND_CATALOG = [
  {
    id: "pixel",
    name: "Google Pixel (4a – 9 Series)",
    category: "supported",
    mode: "Fastboot + init_boot/boot Patch",
    tags: ["Pixel", "Tensor", "Snapdragon", "Fastboot"],
    badge: {
      bn: "সহজে রুটযোগ্য",
      en: "Easy Unlock",
      ar: "سهل الفتح"
    },
    desc: {
      bn: "Google সরাসরি অফিশিয়াল Factory Image দেয় এবং Fastboot আনলক সবচেয়ে সহজ। পিসি বা ২-ফোন OTG দুভাবেই রুট করা যায়।",
      en: "Official factory images are publicly available and Fastboot unlocking is straightforward. Works via PC or 2-Phone OTG.",
      ar: "تتوفر الرومات الرسمية مباشرة وفتح البوتلودر عبر Fastboot سلس للغاية. يدعم الكمبيوتر أو الهاتفين عبر OTG."
    },
    note: {
      bn: "ক্যারিয়ার লকড (Verizon/কিছু জাপানিজ) বাদে সব ইউনিট সাপোর্টেড।",
      en: "All unlocked units supported except carrier-locked variants (e.g., Verizon).",
      ar: "جميع النسخ المفتوحة مدعومة باستثناء بعض نسخ شركات الاتصالات مثل Verizon."
    }
  },
  {
    id: "infinix-tecno-itel",
    name: "Infinix / Tecno / Itel (Transsion)",
    category: "conditional",
    mode: "Fastboot / MTK BROM + Build Check",
    tags: ["Infinix", "Tecno", "Itel", "MTK", "Unisoc"],
    badge: {
      bn: "বিল্ড নম্বর যাচাই সাপেক্ষ",
      en: "Build Check Needed",
      ar: "يتطلب فحص البناء"
    },
    desc: {
      bn: "অনেক মডেলে Fastboot আনলক কাজ করে, আবার কিছু মডেলে MediaTek VCOM/BROM (PC) লাগে। হুবহু Build Number মিলিয়ে স্টক boot.img বের করে রুট করতে হয়।",
      en: "Many models unlock via Fastboot, while others need MediaTek VCOM/BROM (PC). Exact Build Number matching is required to extract stock boot.img.",
      ar: "معظم الموديلات تفتح عبر Fastboot وبعضها يتطلب وضع MediaTek VCOM/BROM عبر الكمبيوتر مع تطابق رقم البناء تماماً."
    },
    note: {
      bn: "সঠিক Build Number দিলে আগে অনলাইনে স্টক ফাইল যাচাই করে নেওয়া হয়।",
      en: "Send your exact Build Number so we can locate the matching stock image before unlocking.",
      ar: "أرسل رقم البناء الدقيق للتحقق من توفر ملف السوفتوير الأصلي قبل البدء."
    }
  },
  {
    id: "xiaomi",
    name: "Xiaomi / Redmi / Poco",
    category: "conditional",
    mode: "Mi Unlock + boot/init_boot Patch",
    tags: ["Xiaomi", "Redmi", "Poco", "MIUI", "HyperOS"],
    badge: {
      bn: "Mi Account অনুমোদন লাগে",
      en: "Mi Account Required",
      ar: "يتطلب حساب Mi"
    },
    desc: {
      bn: "সিম ও Mi Account লিংক করে Mi Unlock দিয়ে বুটলোডার আনলক করতে হয়। HyperOS বা নতুন ফোনে ওয়েটিং টাইম বা অ্যাকাউন্ট পারমিশন চেক করে নিতে হয়।",
      en: "Requires linking a Mi Account & SIM to unlock bootloader via Mi Unlock. HyperOS devices may have account eligibility or wait rules.",
      ar: "يتطلب ربط حساب Mi وشريحة اتصال لفتح البوتلودر عبر أداة Mi Unlock وقد يتطلب فترة انتظار."
    },
    note: {
      bn: "বুটলোডার আগে থেকেই আনলক থাকলে সরাসরি Magisk বা TWRP রুট করা যায়।",
      en: "If bootloader is already unlocked, Magisk or TWRP installation is quick.",
      ar: "إذا كان البوتلودر مفتوحاً مسبقاً فالتنفيذ سريع ومباشر."
    }
  },
  {
    id: "oneplus-nothing-moto",
    name: "OnePlus / Nothing / Motorola",
    category: "supported",
    mode: "Fastboot / Unlock Token",
    tags: ["OnePlus", "Nothing", "Motorola", "Moto"],
    badge: {
      bn: "রুট সাপোর্টেড",
      en: "Root Friendly",
      ar: "يدعم الروت"
    },
    desc: {
      bn: "গ্লোবাল ও আনলকড মডেলগুলোতে Fastboot (Motorola-র ক্ষেত্রে অফিশিয়াল Unlock Key) দিয়ে বুটলোডার আনলক ও Magisk রুট করা যায়।",
      en: "Global unlocked variants support Fastboot unlock (Motorola uses an official unlock token) followed by Magisk patching.",
      ar: "النسخ العالمية المفتوحة تدعم الفتح عبر Fastboot (وموتورولا عبر رمز فك رسمي) ثم التثبيت عبر Magisk."
    },
    note: {
      bn: "কিছু ক্যারিয়ার মডেল (T-Mobile/Verizon) বাদে প্রায় সব মডেল সাপোর্টেড।",
      en: "Almost all global models supported except carrier-locked editions.",
      ar: "معظم النسخ العالمية مدعومة باستثناء النسخ المقفلة على شبكات محددة."
    }
  },
  {
    id: "samsung",
    name: "Samsung Galaxy",
    category: "conditional",
    mode: "Odin Download Mode + Magisk AP",
    tags: ["Samsung", "Galaxy", "Exynos", "Odin", "Knox"],
    badge: {
      bn: "মডেল ও রিজিওন সাপেক্ষ",
      en: "Region Dependent",
      ar: "حسب الموديل والمنطقة"
    },
    desc: {
      bn: "গ্লোবাল/আন্তর্জাতিক (Exynos এবং কিছু Snapdragon) মডেলে Download Mode + Odin (PC) দিয়ে রুট করা যায়। কিন্তু US (U/U1) মডেলে OEM Unlock অপশন থাকে না।",
      en: "International models (Exynos & certain Snapdragon) support Download Mode + Odin (PC). US/Carrier (U/U1) variants block OEM Unlock.",
      ar: "النسخ الدولية تدعم الروت عبر Odin ووضع Download على الكمبيوتر، بينما النسخ الأمريكية تكون مغلقة البوتلودر."
    },
    note: {
      bn: "সতর্কতা: Samsung রুট করলে Knox চিরতরে ট্রিপ (0x1) হয়ে যায় (Samsung Pass/Secure Folder কাজ করবে না)।",
      en: "Warning: Rooting trips Knox permanently (0x1), disabling Samsung Pass & Secure Folder.",
      ar: "تنبيه: الروت يعطّل نظام الحماية Knox نهائياً (Samsung Pass / Secure Folder)."
    }
  },
  {
    id: "oppo-vivo-realme-huawei",
    name: "Realme / Oppo / Vivo / Huawei / Honor",
    category: "restricted",
    mode: "Manufacturer Bootloader Locked",
    tags: ["Realme", "Oppo", "Vivo", "iQOO", "Huawei", "Honor"],
    badge: {
      bn: "সাধারণত লকড / সীমিত",
      en: "Mostly Locked",
      ar: "مغلق من الشركة"
    },
    desc: {
      bn: "এই ব্র্যান্ডগুলোর অধিকাংশ নতুন মডেলে কোম্পানি থেকেই বুটলোডার আনলক বন্ধ রাখা হয়েছে। হাতেগোনা কিছু পুরোনো Realme/Oppo ছাড়া সাধারণত রুট সম্ভব হয় না।",
      en: "Most newer models from these brands block bootloader unlocking at the factory level. Only select older Realme/Oppo models allow unlock.",
      ar: "معظم الأجهزة الحديثة من هذه الشركات تمنع فتح البوتلودر نهائياً باستثناء بعض الموديلات القديمة جداً."
    },
    note: {
      bn: "তবুও আপনার নির্দিষ্ট মডেল নম্বর পাঠালে আমরা চেক করে জানিয়ে দেব কোনো উপায় আছে কি না।",
      en: "You can still send your exact model below and we will verify whether an exception exists.",
      ar: "يمكنك إرسال رقم الموديل أدناه للتحقق مما إذا كانت هناك استثناءات لجهازك."
    }
  }
];
