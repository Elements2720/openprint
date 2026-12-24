# OpenPrint

**تطبيق طباعة مفتوح المصدر لنظام Android (بديل حديث لـ PrinterShare)**  
**Open-source Android universal printing app — no ads, no accounts, no cloud, built for legacy & modern printers.**

[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL%20v3-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84.svg)
![Kotlin + Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF.svg)

---

## لماذا OpenPrint؟ / Why OpenPrint?

- **حل جذري لمشكلة الملفات الكبيرة (PDF 200–500+ صفحة):** يستخدم محرك **MuPDF (`com.artifex.mupdf:fitz`)** للريندر المتدفق صفحة بصفحة بذاكرة ثابتة، مع تحويل مباشر إلى **PCL 5e/5c** مضغوط أو **PostScript** أو **PDF Direct مقسّم تلقائياً** (يمنع امتلاء رامات الطابعات الاستيراد مثل **Ricoh SP 4510DN** ذات رامات 512MB بدون HDD).
- **دعم واسع للطابعات الاستيراد والحديثة:** Ricoh SP/Aficio، HP LaserJet، Kyocera ECOSYS/FS/TASKalfa، Canon i-SENSYS، Konica Minolta bizhub، Xerox WorkCentre، OKI، Brother، Epson.
- **اكتشاف تلقائي ذكي:** يجمع بين **mDNS (JmDNS)** و**مسح الشبكة LAN (Port 9100/631/515)** و**SNMP Printer-MIB (RFC 3805)** و**PJL INFO** و**USB OTG (IEEE 1284 Device ID)**.
- **معالج إعداد الواي فاي السهل (Easy Wi-Fi Setup):** خطوات واضحة بالعربية والإنجليزية لكل ماركة (LAN للراوتر، Wi-Fi Direct، WPS، صفحة الإعدادات).
- **تكامل كامل مع Android:** يظهر في قائمة **طباعة / Print** في واتساب وكروم وأي تطبيق (`OpenPrintService`)، بالإضافة لاستقبال **Share / Open-With**.
- **إعدادات طباعة بمستوى الكمبيوتر:** وش وضهر تلقائي (Hardware Duplex) ويدوي مرشد، نطاق صفحات، فردي/زوجي، عكس الترتيب، 2/4 صفحات بالورقة (N-up)، توفير الحبر، تبييض السكانر، وصفحة اختبار (1 ورقة) + تقرير تشخيص.

---

## المعمارية / Modules

- `:core:model` — نماذج الطابعات، قاعدة توافق الطابعات (من OpenPrinting `foomatic-db`)، وأدلة إعداد الواي فاي.
- `:core:layout` — تخطيط الصفحات، نطاقات الصفحات، N-up، الوش وضهر اليدوي، وتقسيم دفعات PDF.
- `:protocol:pjl` — أوامر PJL، قراءة IEEE 1284 Device ID، وحاقن أوامر PCL5 Duplex.
- `:protocol:ipp` — عميل IPP/IPPS مبني على [`gmuth/ipp-client-kotlin`](https://github.com/gmuth/ipp-client-kotlin).
- `:protocol:transport` — Raw TCP 9100 (JetDirect) وRFC 1179 LPR 515.
- `:discovery:network` — اكتشاف mDNS (`JmDNS`) + مسح الشبكة المتوازي + `SNMP4J`.
- `:testing:fake-printer` — محاكي طابعة Ricoh SP 4510DN وLPR للاختبار الآلي.
- `:app` — واجهة Jetpack Compose (عربي RTL / إنجليزي)، محرك MuPDF المتدفق، USB OTG، و`OpenPrintService`.

---

## البناء والاختبار / Build & Test

```bash
# Run all JVM unit & live loopback protocol tests
./gradlew :core:model:test :core:layout:test :protocol:pjl:test :protocol:ipp:test :protocol:transport:test :discovery:network:test :testing:fake-printer:test

# Build Debug APK
./gradlew :app:assembleDebug
```

APK الناتج: `app/build/outputs/apk/debug/app-debug.apk`

راجع [خطة التنفيذ والمراحل القادمة (Phase 2 GDI NDK & Phase 3 Desktop Companion)](docs/IMPLEMENTATION_PLAN.md).

## الترخيص / License

مرخّص بموجب **GNU Affero General Public License v3.0 (AGPL-3.0)** — راجع [LICENSE](LICENSE) و[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
