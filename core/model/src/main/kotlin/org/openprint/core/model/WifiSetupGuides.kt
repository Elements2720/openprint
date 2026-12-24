package org.openprint.core.model

data class SetupStep(
    val titleAr: String,
    val titleEn: String,
    val bodyAr: String,
    val bodyEn: String
)

data class BrandWifiGuide(
    val id: String,
    val brandAr: String,
    val brandEn: String,
    val examplesAr: String,
    val hasBuiltinWifiUsually: Boolean,
    val recommendedMethodAr: String,
    val recommendedMethodEn: String,
    val lanSteps: List<SetupStep>,
    val wifiDirectOrWpsSteps: List<SetupStep>,
    val defaultWebAdminHint: String
)

object WifiSetupGuides {

    val allBrandGuides: List<BrandWifiGuide> = listOf(
        BrandWifiGuide(
            id = "ricoh",
            brandAr = "ريكو (Ricoh / Aficio)",
            brandEn = "Ricoh / Aficio",
            examplesAr = "SP 4510DN • SP 4310N • SP 3510DN • Aficio MP",
            hasBuiltinWifiUsually = false,
            recommendedMethodAr = "أفضل وأسرع طريقة للريكو الاستيراد: وصّل كابل شبكة (LAN) من البرنتر للراوتر، واطبع من الموبايل بالواي فاي!",
            recommendedMethodEn = "Best for imported Ricoh units: plug an Ethernet cable from the printer into your Wi-Fi router, then print wirelessly from your phone.",
            lanSteps = listOf(
                SetupStep(
                    titleAr = "1. توصيل كابل الشبكة بالراوتر",
                    titleEn = "1. Connect Ethernet to Router",
                    bodyAr = "وصّل كابل نت عادي (RJ45) من ظهر برنتر Ricoh SP 4510DN في أي فتحة LAN فاضية في راوتر الواي فاي.",
                    bodyEn = "Plug a standard Ethernet cable from the back of the Ricoh printer into any free LAN port on your Wi-Fi router."
                ),
                SetupStep(
                    titleAr = "2. تفعيل DHCP أو معرفة الـ IP من الشاشة",
                    titleEn = "2. Verify DHCP / IP on LCD",
                    bodyAr = "من أزرار البرنتر: اضغط [Menu] ← Host Interface ← Network ← DHCP = Active. ولمعرفة الـ IP اطبع صفحة الإعدادات: [Menu] ← List/Test Print ← Config. Page.",
                    bodyEn = "On the printer panel: press [Menu] → Host Interface → Network → DHCP = Active. Print Config. Page under List/Test Print to see its IP."
                ),
                SetupStep(
                    titleAr = "3. البحث التلقائي في OpenPrint",
                    titleEn = "3. Auto-Scan in OpenPrint",
                    bodyAr = "تأكد إن موبايلك على نفس شبكة الواي فاي واضغط «مسح الشبكة» — OpenPrint هيكتشف الريكو تلقائياً عبر SNMP وPort 9100 ويضبط PCL 5e ووش وضهر لوحده.",
                    bodyEn = "Ensure your phone is on the same Wi-Fi and tap Scan Network — OpenPrint discovers the Ricoh via SNMP/Port 9100 and auto-configures PCL5e + Duplex."
                )
            ),
            wifiDirectOrWpsSteps = listOf(
                SetupStep(
                    titleAr = "لو راكب كارت Wi-Fi إضافي (نادر في الاستيراد)",
                    titleEn = "If Optional Wireless Card is Installed",
                    bodyAr = "افتح [Menu] ← Host Interface ← Wireless LAN ← Communication Mode ← Infrastructure ثم اربطها بشبكة البيت أو اضغط زر WPS في الراوتر.",
                    bodyEn = "Open [Menu] → Host Interface → Wireless LAN → Infrastructure and join your router or use WPS."
                ),
                SetupStep(
                    titleAr = "إعداد متقدم من Web Image Monitor",
                    titleEn = "Web Image Monitor",
                    bodyAr = "بعد ما البرنتر تاخد IP، تقدر تفتح صفحة الإعدادات الرسمية مباشرة من التطبيق (http://<IP>) لتعديل حجم الـ RAM Disk أو تثبيت IP ثابت.",
                    bodyEn = "Once connected, open Web Image Monitor (http://<IP>) directly from OpenPrint to configure static IP or RAM Disk."
                )
            ),
            defaultWebAdminHint = "Ricoh Web Image Monitor (http://<IP>/)"
        ),
        BrandWifiGuide(
            id = "hp",
            brandAr = "إتش بي (HP LaserJet / Inkjet)",
            brandEn = "HP LaserJet / DeskJet / Smart Tank",
            examplesAr = "P2055dn • M401 • 4250 • P3015 • 408dn • CP1525 • Smart Tank",
            hasBuiltinWifiUsually = false,
            recommendedMethodAr = "للموديلات المكتبية (N / DN): كابل LAN في الراوتر. لموديلات الواي فاي (W / DW): WPS أو Wi-Fi Direct.",
            recommendedMethodEn = "For N/DN office lasers: Ethernet to router. For W/DW models: WPS or Wi-Fi Direct.",
            lanSteps = listOf(
                SetupStep(
                    titleAr = "1. وصّل كابل LAN بالراوتر",
                    titleEn = "1. Connect Ethernet to Router",
                    bodyAr = "وصّل كابل الشبكة بين البرنتر والراوتر وانتظر 15 ثانية حتى تثبت لمبة الشبكة الخضراء.",
                    bodyEn = "Connect Ethernet from printer to router and wait 15 seconds for the link LED."
                ),
                SetupStep(
                    titleAr = "2. مسح تلقائي أو طباعة صفحة الشبكة",
                    titleEn = "2. Auto-Scan or Print Network Page",
                    bodyAr = "اضغط «مسح الشبكة» في التطبيق. لو احتجت الـ IP يدوياً: اضغط مطولاً على زر Go/OK لمدة 5 ثواني لطباعة Configuration Page.",
                    bodyEn = "Tap Scan Network in OpenPrint. For manual IP, hold Go/OK for 5 seconds to print a Configuration Page."
                )
            ),
            wifiDirectOrWpsSteps = listOf(
                SetupStep(
                    titleAr = "الربط السريع بزر WPS",
                    titleEn = "WPS Push-Button Setup",
                    bodyAr = "اضغط زر Wi-Fi في البرنتر 3 ثواني لحد ما ينور متقطع، ثم اضغط زر WPS في الراوتر خلال دقيقتين.",
                    bodyEn = "Hold the printer Wi-Fi button for 3 seconds until blinking, then press WPS on your router within 2 minutes."
                ),
                SetupStep(
                    titleAr = "الربط بدون راوتر (Wi-Fi Direct)",
                    titleEn = "Wi-Fi Direct (No Router)",
                    bodyAr = "افتح واي فاي الموبايل واتصل بالشبكة اللي بتبدأ بـ DIRECT-xx-HP (الباسورد الافتراضي غالباً 12345678 أو مكتوب في ورقة المعلومات)، ثم ارجع لـ OpenPrint.",
                    bodyEn = "Connect your phone Wi-Fi to DIRECT-xx-HP (default password usually 12345678 or on info sheet), then return to OpenPrint."
                )
            ),
            defaultWebAdminHint = "HP Embedded Web Server (http://<IP>/)"
        ),
        BrandWifiGuide(
            id = "kyocera",
            brandAr = "كيوسيرا (Kyocera / Triumph-Adler)",
            brandEn = "Kyocera ECOSYS / FS / TASKalfa",
            examplesAr = "FS-1325 • FS-2020D • ECOSYS P2040 • M6535 • TASKalfa",
            hasBuiltinWifiUsually = false,
            recommendedMethodAr = "وصّل كابل LAN بالراوتر — كيوسيرا بتشتغل ممتاز مع PCL5e (preset fs600) وPostScript وPDF Direct.",
            recommendedMethodEn = "Connect Ethernet to router — Kyocera works great over PCL5e, PostScript, and PDF Direct.",
            lanSteps = listOf(
                SetupStep(
                    titleAr = "1. توصيل كابل الشبكة",
                    titleEn = "1. Plug Ethernet Cable",
                    bodyAr = "وصّل كابل الشبكة من كيوسيرا للراوتر. لطباعة الـ IP: القائمة System Menu ← Report ← Status Page.",
                    bodyEn = "Plug Ethernet to router. To check IP: System Menu → Report → Status Page."
                ),
                SetupStep(
                    titleAr = "2. مسح الشبكة في OpenPrint",
                    titleEn = "2. Auto-Scan in OpenPrint",
                    bodyAr = "اضغط «مسح الشبكة» وهيتم تفعيل وضع Kyocera PCL تلقائياً.",
                    bodyEn = "Tap Scan Network; OpenPrint automatically selects the Kyocera PCL profile."
                )
            ),
            wifiDirectOrWpsSteps = listOf(
                SetupStep(
                    titleAr = "Wi-Fi Direct في الموديلات الحديثة (DW)",
                    titleEn = "Wi-Fi Direct (DW Models)",
                    bodyAr = "من System Menu ← System/Network ← Wi-Fi Direct ← On، واتصل بالشبكة من الموبايل.",
                    bodyEn = "Go to System Menu → System/Network → Wi-Fi Direct → On, then connect from phone."
                )
            ),
            defaultWebAdminHint = "Kyocera Command Center RX (http://<IP>/)"
        ),
        BrandWifiGuide(
            id = "canon",
            brandAr = "كانون (Canon i-SENSYS / PIXMA)",
            brandEn = "Canon i-SENSYS / imageRUNNER / PIXMA",
            examplesAr = "LBP214dw • MF Series • imageRUNNER • PIXMA G-Series",
            hasBuiltinWifiUsually = true,
            recommendedMethodAr = "لموديلات DW/Wi-Fi: اربطها بالراوتر عبر WPS أو القائمة، ثم مسح تلقائي. (تنبيه: LBP2900/6000 تحتاج USB + المرحلة الثانية).",
            recommendedMethodEn = "For DW/Wi-Fi models: connect via WPS or LAN, then auto-scan.",
            lanSteps = listOf(
                SetupStep(
                    titleAr = "1. توصيل LAN أو Wi-Fi",
                    titleEn = "1. Connect via LAN or Wi-Fi",
                    bodyAr = "في موديلات i-SENSYS (زي LBP214dw): Menu ← Preferences ← Network ← Wireless LAN أو وصّل كابل LAN مباشرة بالراوتر.",
                    bodyEn = "On i-SENSYS models: Menu → Preferences → Network → Wireless LAN, or plug Ethernet into your router."
                ),
                SetupStep(
                    titleAr = "2. تفعيل IPP / Port 9100",
                    titleEn = "2. Auto-Discover in OpenPrint",
                    bodyAr = "اضغط «مسح الشبكة» في OpenPrint — سيتم اكتشافها عبر mDNS وSNMP فوراً.",
                    bodyEn = "Tap Scan Network — OpenPrint detects it via mDNS and SNMP."
                )
            ),
            wifiDirectOrWpsSteps = listOf(
                SetupStep(
                    titleAr = "ربط سريع بـ Wi-Fi Direct أو WPS",
                    titleEn = "Direct Connection / WPS",
                    bodyAr = "من شاشة البرنتر اختر Direct Connection أو اضغط زر Wi-Fi مع زر WPS في الراوتر.",
                    bodyEn = "Select Direct Connection on the printer panel or pair via router WPS button."
                )
            ),
            defaultWebAdminHint = "Canon Remote UI (http://<IP>/)"
        ),
        BrandWifiGuide(
            id = "brother_xerox_konica_oki",
            brandAr = "برازر • زيروكس • كونيكا • أوكي • إيبسون",
            brandEn = "Brother • Xerox • Konica Minolta • OKI • Epson",
            examplesAr = "Brother HL-L2340 • Xerox WorkCentre • Konica bizhub • OKI B431/432 • Epson EcoTank",
            hasBuiltinWifiUsually = false,
            recommendedMethodAr = "وصّل كابل الشبكة بالراوتر (أو اربطها بالواي فاي عبر WPS) ثم اضغط «مسح الشبكة» في التطبيق.",
            recommendedMethodEn = "Connect Ethernet to your router (or join Wi-Fi via WPS), then tap Scan Network.",
            lanSteps = listOf(
                SetupStep(
                    titleAr = "1. توصيل الشبكة (LAN أو Wi-Fi)",
                    titleEn = "1. Connect to Network",
                    bodyAr = "وصّل الطابعة بنفس الراوتر المتصل به موبايلك (بكابل LAN أو Wi-Fi من قائمة Network Settings في الطابعة).",
                    bodyEn = "Connect the printer to the same router as your phone via Ethernet or its Network Settings menu."
                ),
                SetupStep(
                    titleAr = "2. فحص تلقائي للقدرات",
                    titleEn = "2. Automatic Capability Probe",
                    bodyAr = "اضغط «مسح الشبكة» — لو البرنتر بتفهم IPP/Mopria (زي Epson/Brother الحديثة) هنطبع بـ PWG-Raster، ولو مكتبية قديمة (زي Konica/OKI/Xerox) هنطبع بـ PCL5e أو PostScript.",
                    bodyEn = "Tap Scan Network — OpenPrint selects PWG-Raster/IPP for modern units or PCL5e/PostScript for legacy office lasers."
                )
            ),
            wifiDirectOrWpsSteps = listOf(
                SetupStep(
                    titleAr = "الربط عبر WPS",
                    titleEn = "WPS Pairing",
                    bodyAr = "فعّل WPS من قائمة الشبكة على الطابعة ثم اضغط زر WPS على الراوتر لمدة ثانيتين.",
                    bodyEn = "Start WPS on the printer network menu, then press WPS on your router for 2 seconds."
                )
            ),
            defaultWebAdminHint = "Printer Web Panel (http://<IP>/)"
        )
    )
}
