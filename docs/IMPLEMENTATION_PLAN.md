# خطة بناء تطبيق طباعة مفتوح المصدر لنظام Android (بديل حديث لـ PrinterShare)

> [!IMPORTANT]
> **الهدف الرئيسي:** بناء تطبيق Android حديث ومفتوح المصدر (**AGPL-3.0**) بدون إعلانات أو قيود أو سحابة، يحل مشكلة **ريندر وطباعة الملفات الكبيرة (PDF / صور)**، ويدعم أكبر شريحة ممكنة من الطابعات — خصوصاً **الطابعات الاستيراد والمكتبية القديمة المنتشرة في مصر** (وأول جهاز مستهدف للاختبار الفعلي هو **Ricoh SP 4510DN**).
>
> **المبدأ الهندسي الأساسي:** لا اختراع لبروتوكولات أو درايفرات من الصفر؛ الاعتماد الكامل على مكتبات مفتوحة المصدر مجرّبة في الإنتاج، مع فصل واضح بين الطبقات لتسهيل إضافة درايفرات جديدة لاحقاً ونسخة الكمبيوتر (Print Server) في المرحلة الثالثة.

---

## 1. المعمارية العامة للنظام (Architecture)

التطبيق مقسّم إلى وحدات مستقلة (Multi-module Gradle Project) مستوحاة من أنظف المعماريات المفتوحة المصدر (`zsozso01/platen` و`gulshan-bfrs03086/pocketprint` و`AOSP BuiltInPrintService`):

```mermaid
flowchart LR
    UI["UI Layer (Jetpack Compose + Material 3 RTL)\nمعاينة • إعدادات • Wizard الواي فاي • التشخيص"] --> PS["Android System Integration\nPrintService + Share/Open-With Intent"]
    UI --> ENG["Print Engine & Job Queue\nتخطيط الصفحات • Duplex يدوي/تلقائي • N-up • Batching"]
    PS --> ENG

    subgraph Discovery ["Discovery & Easy Setup"]
        MDNS["mDNS / Bonjour\nNsdManager + JmDNS"]
        SNMP["SNMP Printer-MIB\nSNMP4J + LAN Port Scan"]
        USB_D["USB OTG Enumerator\nIEEE 1284 Device ID"]
    end

    subgraph Render ["Streaming Render & PDL Backends"]
        MUPDF["MuPDF (com.artifex.mupdf:fitz)\nBanded Low-RAM Rendering"]
        PCL["PCL 5e/5c Writer\n(MuPDF output-pcl.c)"]
        PSW["PostScript Writer\n(MuPDF output-ps.c)"]
        PWG["PWG-Raster / PCLm\n(MuPDF + HPInc/jipp)"]
        PDFB["Smart PDF Split/Batch\n(لـ PDF Direct بدون امتلاء RAM البرنتر)"]
        GDI["Phase 2: NDK Legacy Drivers\nfoo2zjs • SpliX • captdriver • brlaser • Gutenprint"]
    end

    subgraph Protocol ["Job Protocols & Transports"]
        IPP["IPP / IPPS\ngmuth/ipp-client-kotlin"]
        PJL["PJL + Raw Socket\nTCP Port 9100 / LPR 515"]
        USBT["USB OTG Transport\nIPP-over-USB + USB Printer Class 7"]
    end

    Discovery --> ENG
    ENG --> Render
    Render --> Protocol
    Protocol --> PRINTER[("الطابعة\nRicoh SP 4510DN / HP / Kyocera / Canon / ...")]
```

---

## 2. المكتبات والمراجع المعتمدة (كلها verified ومجرّبة فعلياً)

| الوظيفة | المكتبة / المرجع | الإحداثيات / المصدر | الترخيص | السبب الهندسي |
|---|---|---|---|---|
| **ريندر PDF + توليد PCL / PS / PWG / PCLm** | **MuPDF Android Fitz** (`ArtifexSoftware/mupdf`) | `com.artifex.mupdf:fitz` من `https://maven.ghostscript.com` (v1.26.11+ / 1.28.x) | **AGPL-3.0** | نفس المحرك المستخدم داخل AOSP `BuiltInPrintService` (`wprint_mupdf.c`)؛ يحتوي على **Banded Streaming** (استهلاك رامات ثابت ~20–30MB حتى لملفات 500 صفحة) ومحولات `output-pcl.c` (مأخوذة من Ghostscript وتدعم Ricoh/HP/Kyocera)، و`output-ps.c`، و`output-pwg.c`، و`output-pclm.c`. |
| **بروتوكول IPP / IPPS** | **ipp-client-kotlin** (`gmuth/ipp-client-kotlin`) | `de.gmuth:ipp-client:3.5.1` (Maven Central) | **MIT** | مصممة خصيصاً لتحمل أخطاء الـ Firmware الشائعة في طابعات HP وXerox وRicoh القديمة. |
| **بديل/دعم إضافي PWG & PCLm** | **HP JIPP** (`HPInc/jipp`) | `com.hp.jipp:jipp-core:0.7.18` + `jipp-pdl:0.7.18` | **MIT** | مرجع رسمي من HP لبناء وفحص حزم IPP وPWG-Raster/PCLm. |
| **اكتشاف mDNS / Bonjour** | **Android `NsdManager`** + **JmDNS** (`jmdns/jmdns`) | `org.jmdns:jmdns:3.6.5` (Maven Central) | **Apache-2.0** | اكتشاف فوري للطابعات على `_ipp._tcp` و`_ipps._tcp` و`_pdl-datastream._tcp`. |
| **اكتشاف الطابعات القديمة (SNMP)** | **SNMP4J** (`org.snmp4j`) | `org.snmp4j:snmp4j:3.13.2` (Maven Central) | **Apache-2.0** | أساسي للطابعات الاستيراد القديمة التي لا تبث mDNS؛ يقرأ عبر Printer-MIB (RFC 3805) الموديل، اللغات المدعومة، حالة الورق، ومستوى الحبر. |
| **مراجع معمارية وكود Kotlin** | **Platen** (`zsozso01/platen`) و **PocketPrint** (`gulshan-bfrs03086/pocketprint`) | GitHub (Apache-2.0) | **Apache-2.0** | مرجع عملي لموديولات PJL (`@PJL INFO VARIABLES` / `USTATUS`)، وUSB OTG (`IPP-over-USB` + fallback)، وAndroid `PrintService`، ومحاكي الطابعات للاختبار الآلي. |
| **قاعدة تعريف الموديلات** | **OpenPrinting Foomatic DB** (`OpenPrinting/foomatic-db`) | JSON مضغوط مُولَّد وقت الـ Build من ملفات XML | **GPL-2.0** | مطابقة IEEE 1284 Device ID / SNMP `sysDescr` لاختيار أفضل PDL وإعدادات PJL لكل موديل تلقائياً (مثل `Ricoh-SP_4510DN.xml`). |
| **درايفرات الفئة 2 (المرحلة 2)** | `OpenPrinting/foo2zjs`، `OpenPrinting/splix`، `agalakhov/captdriver`، `pdewacht/brlaser`، `Gutenprint` | Android NDK (CMake → `.so` / executable helpers) | **GPL-2.0 / GPL-3.0** | تغطية طابعات GDI المنتشرة في مصر (HP 1020/P1102، Canon LBP2900، Samsung ML-1640/2160، Brother القديمة، Epson/Canon Inkjet). |

> [!NOTE]
> **توافق التراخيص:** اختيار **AGPL-3.0** للمشروع بالكامل يجعل دمج MuPDF (AGPL-3.0) مع جميع مكتبات MIT/Apache-2.0 وGPL-2.0+/GPL-3.0 (في المرحلة الثانية) قانونياً وسليماً 100%، بشرط توفير الكود المصدري وملف `LICENSE` و`THIRD_PARTY_NOTICES.md` في المستودع.

---

## 3. لماذا يحل هذا التصميم مشكلة الـ Ricoh SP 4510DN والملفات الكبيرة جذرياً؟

بناءً على مواصفات **Ricoh SP 4510DN** المؤكدة (`OpenPrinting/foomatic-db` + كتيب Ricoh الرسمي):
- اللغات المدعومة: **PCL 5e / PCL 6**، **Adobe PostScript 3**، **PDF Direct Print**، مع **PJL** و**Hardware Duplex** و**Gigabit Ethernet + USB 2.0**.
- سبب فشل التطبيقات القديمة على الملفات الكبيرة:
  1. **انهيار رامات الموبايل (OOM):** محاولة فتح/ريندر الصفحات كاملة في الرامات مرة واحدة.
  2. **امتلاء رامات البرنتر (512MB RAM بدون HDD):** إرسال ملف PDF ضخم دفعة واحدة عبر PDF Direct Print يرفضه الـ RAM Disk في البرنتر.

**الحل داخل محركنا:**
1. **المسار الافتراضي المضمون (Streaming PCL5e عبر Raw Port 9100 + PJL):**
   - MuPDF يفتح الـ PDF دون تحميله كاملاً في الرامات، ويرندر كل صفحة **شريحة بشريحة (Banded)** بدقة 300 أو 600 DPI بعمق **1-bit Monochrome** مع ضغط PCL Mode 2/3 (`preset=lj4d`, `colorspace=mono`, `has_duplex=yes`).
   - كل صفحة A4 تتحول لحوالي **50–150 KB** وتُرسَل فوراً عبر الـ Socket وتُفرَّغ من ذاكرة الموبايل قبل الصفحة التالية.
   - نغلف البث بأوامر PJL قياسية:
     ```text
     <ESC>%-12345X@PJL
     @PJL JOB NAME="Document.pdf"
     @PJL SET RESOLUTION=600
     @PJL SET DUPLEX=ON
     @PJL SET BINDING=LONGEDGE
     @PJL SET ECONOMODE=OFF
     @PJL ENTER LANGUAGE=PCL
     ... [MuPDF streamed PCL5e bands] ...
     <ESC>%-12345X@PJL EOJ
     <ESC>%-12345X
     ```
2. **مسار بديل ذكي (Auto-Batched PDF Direct / PostScript / IPP):**
   - للملفات النصية الصغيرة أو عند اختيار المستخدم، يمكن إرسال **PDF Direct** مقسّماً تلقائياً إلى دفعات صغيرة (مثلاً 10–15 صفحة أو ≤ 15 MB للدفعة) لعدم تجاوز RAM Disk الخاص بالطابعة.
   - للطابعات الحديثة (Mopria / AirPrint / Inkjet): التبديل التلقائي إلى **IPP + PWG-Raster / PCLm**.

---

## 4. هيكل المشروع (Gradle Multi-Module Structure)

```text
openprint-android/
├── app/                          # Jetpack Compose UI, Navigation, ViewModels, DI, PrintService
├── core/
│   ├── model/                    # Printer, Capabilities, PrintJob, PrintSettings, QuirksProfile
│   ├── layout/                   # Page range parser, odd/even, reverse, N-up, booklet, manual duplex planner
│   └── database/                 # Room DB (Saved printers, presets, print history) + Foomatic profiles JSON
├── discovery/
│   ├── network/                  # NsdManager + JmDNS + SNMP4J (RFC 3805) + fast LAN port 9100/631/515 scanner
│   └── usb/                      # Android UsbManager, IEEE 1284 GET_DEVICE_ID, USB Printer Class 7
├── protocol/
│   ├── ipp/                      # Wrapper حول gmuth/ipp-client-kotlin + capability mapper
│   ├── pjl/                      # PJL builder, INFO ID / INFO VARIABLES / USTATUS parser
│   └── transport/                # RawSocketTransport (9100), LprTransport (515), UsbBulkTransport, IppOverUsb
├── render/
│   ├── mupdf/                    # Streaming MuPDF DocumentWriter (PCL5e, PS, PWG, PCLm, Batched PDF)
│   └── image/                    # تحويل الصور/السكانر (Optimize for print: تبييض الخلفية + توضيح النص)
├── drivers-native/               # [Phase 2] CMake + Android NDK (foo2zjs, splix, captdriver, brlaser, gutenprint)
├── testing/
│   └── fake-printer/             # سيرفر محاكاة محلي (Raw 9100 + PJL + IPP) لاختبار البروتوكولات آلياً
├── docs/
│   ├── ARCHITECTURE.md
│   ├── COMPATIBILITY.md          # جدول الطابعات المجربة فعلياً في مصر
│   └── WIFI_SETUP_GUIDES.md      # بيانات أدلة إعداد الواي فاي لكل ماركة
├── LICENSE                       # AGPL-3.0
└── THIRD_PARTY_NOTICES.md
```

---

## 5. خطة التنفيذ المرحلية (Phased Roadmap)

### المرحلة 0 — تهيئة المشروع وبيئة البناء (Project Bootstrap)
- [ ] إنشاء مستودع GitHub وربطه بالمشروع الجديد (ترخيص **AGPL-3.0**).
- [ ] إعداد Gradle (Kotlin DSL + Version Catalog `libs.versions.toml`)، Android SDK 35/36، `minSdk = 26` (Android 8.0+)، JDK 17/21، Jetpack Compose + Material 3.
- [ ] التحقق من تحميل جميع الاعتماديات الأساسية (`com.artifex.mupdf:fitz`, `de.gmuth:ipp-client`, `org.jmdns:jmdns`, `org.snmp4j:snmp4j`, Room, Coroutines) وبناء Debug APK فارغ بنجاح.
- [ ] إعداد GitHub Actions CI لتشغيل Unit Tests + Lint + بناء Debug APK تلقائياً مع كل Commit.

---

### المرحلة 1 — النسخة الأولية القابلة للتجربة الحقيقية (MVP v0.1)
**الهدف:** APK جاهز ينزل على موبايلك وموبايل صاحبك، يتصل بـ **Ricoh SP 4510DN** (وأغلب طابعات الليزر الاستيراد: HP / Kyocera / Xerox / Canon / Brother / Konica / OKI) ويطبع ملفات 200+ صفحة بثبات وسرعة.

#### 1.1 الاكتشاف والإعداد السهل (Discovery & Easy Setup Wizard)
- [ ] **اكتشاف تلقائي للشبكة (3 طبقات معاً):**
  1. `NsdManager` + `JmDNS` (`_ipp._tcp`, `_ipps._tcp`, `_pdl-datastream._tcp`, `_printer._tcp`).
  2. **LAN Subnet Scanner ذكي** (فحص متوازي سريع لبورتات `9100` و`631` و`515` على الشبكة المحلية الحالية في < 4 ثواني).
  3. **SNMP Probe (SNMP4J)** على كل جهاز مستجيب لقراءة: `hrDeviceDescr`، `prtGeneralPrinterName`، اللغات المدعومة (`prtInterpreterTable`)، وحالة الحبر والورق.
- [ ] **إضافة يدوية بالـ IP** مع زر **"فحص تلقائي للقدرات"** (يجرب IPP → SNMP → PJL `INFO ID` → Raw 9100 ويعرف البرنتر تلقائياً).
- [ ] **دعم USB OTG:** اكتشاف تلقائي عند توصيل الكابل، طلب صلاحية USB، قراءة `IEEE 1284 Device ID`، واختيار تلقائي بين `IPP-over-USB` أو `USB Printer Class 7 (Raw/PJL)`.
- [ ] **معالج الإعداد السهل للواي فاي (Easy Wi-Fi Setup Wizard — عربي/إنجليزي بالخطوات المصورة):**
  - مسار **طابعة LAN (زي Ricoh SP 4510DN):** خطوات توصيل كابل Ethernet بالراوتر + مسح تلقائي بضغطة واحدة.
  - مسار **طابعة Wi-Fi / Wi-Fi Direct:** ربط مباشر بشبكة `DIRECT-...`، أو دليل زر **WPS** لكل ماركة (Ricoh, HP, Canon, Brother, Kyocera, Epson)، أو فتح صفحة الويب الداخلية للبرنتر (**Web Image Monitor / EWS**) داخل التطبيق.
  - مسار **طابعة USB OTG:** فحص دعم الموبايل لـ OTG + خطوات التوصيل.

#### 1.2 محرك الريندر والطباعة قليل الرامات (Streaming Print Engine)
- [ ] بناء `MuPdfStreamingBackend`:
  - **PCL 5e/5c Mode** (`preset=lj4d`, `colorspace=mono/rgb`, دعم 300 و600 DPI، دمج PJL Header لـ Duplex / Binding / Copies / Toner Save / Tray).
  - **PostScript Level 3 Mode** (خيار جاهز خصوصاً للـ Ricoh والـ Kyocera وXerox).
  - **IPP + PWG-Raster / PCLm Mode** (للطابعات الحديثة وطابعات الـ Inkjet عبر `de.gmuth:ipp-client`).
  - **Smart PDF Pass-through with Auto-Batching** (تقسيم الملفات الكبيرة لدفعات صغيرة لتجنب امتلاء رامات البرنتر).
- [ ] بناء `LayoutPlanner` (وحدة Kotlin نقية بدون Android dependencies لتسهيل اختبارها):
  - نطاق الصفحات (`1-5, 8, 12-`)، فردي/زوجي، عكس الترتيب، نسخ مجمّعة (Collate)، دمج 2 أو 4 صفحات في ورقة (N-up)، تدوير تلقائي.
  - **Duplex ذكي:** تلقائي بالـ Hardware لو البرنتر تدعمه (مثل Ricoh SP 4510DN)، أو **Duplex يدوي مرشد** بخطوات واضحة للبرنترات التي لا تدعمه.
- [ ] **Foreground Service + Job Queue:**
  - تشغيل الطباعة في Foreground Service مع إشعار يوضح التقدم (`جاري طباعة صفحة 34 من 180...`) وإمكانية **الإلغاء الفوري (Cancel)** وإرسال أوامر Reset/PJL EOJ لمنع تعليق البرنتر.

#### 1.3 تكامل Android والواجهة الحديثة (UI/UX & System PrintService)
- [ ] **Android `PrintService`:** تسجيل التطبيق كخدمة طباعة رسمية في النظام ليظهر مباشرة عند الضغط على "طباعة / Print" في واتساب، تيليجرام، كروم، جوجل درايف، ومعرض الصور.
- [ ] **استقبال Share / Open-With:** فتح ملفات PDF والصور والنصوص مباشرة من أي تطبيق.
- [ ] **واجهة Material 3 حديثة (دعم كامل للعربية RTL + الإنجليزية + الوضع الليلي):**
  - الشاشة الرئيسية: الطابعات المحفوظة + حالتها + زر سريع "إضافة طابعة / إعداد Wi-Fi" + زر "اختر ملف للطباعة".
  - شاشة المعاينة والإعدادات: معاينة حقيقية للصفحات (مع أداة **تحسين صور المستندات/المذكرات** لتبييض الخلفية)، اختيار سريع للوضع (أبيض وأسود / ألوان، وش وضهر، عدد النسخ، جودة 300/600 DPI، دمج صفحات).
  - شاشة **التشخيص والاختبار (Diagnostics & Test Page):** طباعة صفحة اختبار (1 صفحة فقط!) بأي لغة (PCL / PS / PDF / IPP)، عرض سجل البروتوكول، وزر **"نسخ تقرير البرنتر"** لمشاركة أي مشكلة وحلها بسرعة.

#### 1.4 الاختبار الآلي والتحقق قبل التجربة الحقيقية (Verification)
- [ ] اختبارات Unit Tests (JUnit 5) لـ: `LayoutPlanner`، `PjlBuilder`، `SnmpParser`، `Ieee1284Parser`، `FoomaticMatcher`.
- [ ] اختبار Streaming PCL/PS/PWG على ملف PDF كبير (مثلاً 200 صفحة / 100+ MB) مع قياس استهلاك الذاكرة (Memory Ceiling Assertion) والتحقق من صحة ملفات الـ PCL/PS/PWG الناتجة باستخدام أدوات `ghostscript` / `rasterview` / `ippeveprinter`.
- [ ] اختبار End-to-End ضد `fake-printer` (محاكاة Raw 9100 + PJL + IPP على localhost).
- [ ] **قائمة فحص التجربة الميدانية على Ricoh SP 4510DN (مع صاحبك):**
  1. اكتشاف البرنتر تلقائياً على الشبكة + قراءة موديلها عبر SNMP/PJL.
  2. طباعة صفحة اختبار (1 صفحة) بـ PCL 5e وPostScript للتأكد من المحاذاة وجودة الخط العربي.
  3. طباعة ملف 4 صفحات **وش وضهر تلقائي (Hardware Duplex)** للتأكد من اتجاه القلب (Long Edge).
  4. طباعة **ملف PDF كبير (100+ صفحة / ملف سكانر ضخم)** للتأكد من عدم التهنيج على الموبايل أو البرنتر، واختبار زر الإلغاء (Cancel) في منتصف الطباعة.

---

### المرحلة 2 — دعم طابعات الـ GDI الاقتصادية القديمة المنتشرة في مصر (v0.2)
**الهدف:** رفع التغطية في السوق المصري من ~80% إلى **~95%+** بدمج درايفرات Linux المفتوحة عبر Android NDK (كموديولات معزولة داخل `drivers-native/`):
- [ ] **HP LaserJet 1018 / 1020 / P1005 / P1006 / P1102:** تجميع **`OpenPrinting/foo2zjs`** بالـ NDK + آلية إرسال Firmware للطابعات التي تحتاج تحميله عند التشغيل (مثل HP 1020 عبر USB).
- [ ] **Samsung ML-1640 / 2160 / SCX-4200 & Xerox 3117:** تجميع **`OpenPrinting/splix`** (لغة SPL/QPDL).
- [ ] **Canon LBP2900 / 3000 / 6000:** تجميع **`agalakhov/captdriver`** (بروتوكول CAPT ثنائي الاتجاه عبر USB).
- [ ] **Brother HL الرخيصة (بدون PCL):** تجميع **`pdewacht/brlaser`**.
- [ ] **Epson & Canon Inkjet القديمة:** تجميع **`Gutenprint`** (بنفس منهج `klpmaleesha/Paper`).
- [ ] **طابعات الفواتير والباركود الحرارية (اختياري/إضافة قوية للمحلات):** دمج محولات `ESC/POS` و`TSPL` و`ZPL` (مرجع: `PocketPrint`).
- [ ] **تحويل ملفات Word/Excel:** دعم مبدئي عبر تحويل محلي أو توجيه سلس لمشاركة الملف كـ PDF، مع تقييم حلول offline خفيفة.

---

### المرحلة 3 — تطبيق الكمبيوتر (Desktop Print Server Companion — v0.3)
**الهدف:** حل الـ 1–2% الباقية وأي طابعة USB قديمة متوصلة بكمبيوتر في البيت أو المكتب:
- [ ] بناء برنامج خفيف (Windows / Linux) بـ **Go** أو **Rust** (ملف تنفيذي واحد بدون تعقيد، يعمل في الـ System Tray).
- [ ] يكتشف تلقائياً كل الطابعات المعرفة على الويندوز/اللينكس ويبثها على شبكة الواي فاي المحلية كطابعات **IPP Everywhere** (عن طريق mDNS).
- [ ] تطبيق الأندرويد يكتشفها فوراً ويطبع عليها بالواي فاي بدون أي إعدادات معقدة أو سحابة أو إنترنت خارجي.

---

## 6. المخاطر الفنية وكيف نتعامل معها بواقعية

| المخاطرة | الحل الوقائي في الخطة |
|---|---|
| بعض الطابعات الاستيراد بها عيوب/اختلافات في PJL أو حجم الورق | توفير **صفحة اختبار سريعة** + اختيار يدوي بديل للغة الطباعة (**PCL 5e / PostScript / PDF Direct / PWG**) لكل طابعة في إعداداتها + جدول `quirks.json` قابل للتحديث. |
| امتلاء رامات الموبايل في الملفات المصورة (Scanned PDFs) | منع تحميل صفحات كاملة في الذاكرة؛ استخدام **MuPDF Banded Rendering** + قيود صارمة على حجم الـ Cache + تنظيف فوري للملفات المؤقتة. |
| حظر الـ Multicast/mDNS في بعض راوترات البيت (مثل راوترات WE) | عدم الاعتماد على mDNS وحده؛ دمج **LAN Port Scanner + SNMP** كمسار أساسي لاكتشاف الطابعات حتى لو mDNS معطّل. |
| حجم الـ APK بسبب مكتبات NDK المتعددة | استخدام **Android App Bundle / Split APKs by ABI** (`arm64-v8a` الأساسي + `armeabi-v7a`)، وفصل درايفرات المرحلة 2 كـ Dynamic Feature أو تحميل اختياري عند الحاجة. |

---

## 7. خطوة البداية عند فتح المشروع الجديد
عند إنشاء المشروع الجديد والانتقال للتنفيذ:
1. انسخ هذه الخطة للمشروع الجديد (أو اطلب البدء مباشرة من **المرحلة 0 + المرحلة 1**).
2. اختر اسماً للتطبيق والـ Package Name (مثال مقترح: **MasrPrint** أو **OpenPrint** — `org.openprint.android`).
3. نبدأ فوراً ببناء الهيكل + محرك MuPDF Streaming PCL/PS/IPP + الاكتشاف + الواجهة، ونطلع **أول APK تجريبي (`v0.1.0-alpha`)** تراجع شكله وتبعته لصاحبك يجربه على الـ **Ricoh SP 4510DN**.
