# saied vpn — نسخه دوهسته‌ای v3 (Xray-core + sing-box + VpnService)

این نسخه با حفظ کامل ظاهر `saied vpn` به صورت **دوهسته‌ای** طراحی شده تا هم تمام کانفیگ‌های جدید **Xray** و هم پروتکل‌های مبتنی بر QUIC/UDP مثل **Hysteria2**، **Hysteria v1** و **TUIC** را اجرا کند.

## پروتکل‌های پشتیبانی‌شده
* **هسته Xray (`libxray.so`):**
  * `vless://` (شامل Reality، Vision، WS، gRPC، HTTPUpgrade، XHTTP، TLS، TCP/HTTP، mKCP)
  * `vmess://`
  * `trojan://`
  * `ss://` (Shadowsocks استاندارد روی TCP)
* **هسته sing-box (`libsingbox.so`):**
  * `hy2://` و `hysteria2://` (شامل `obfs=salamander`، پورت‌چرخشی `mport`، `hop_interval`، `upmbps`/`downmbps`، `sni`، `alpn`، `insecure`)
  * `hysteria://` (نسخه ۱ روی UDP شامل `auth`، `obfsParam`، `upmbps`/`downmbps`)
  * `tuic://` (شامل `congestion_control`، `udp_relay_mode`، `reduce_rtt`، `alpn`، `disable_sni`)
* **پشتیبانی‌نشده:** `ssr://` (ShadowsocksR) نه در Xray رسمی و نه در sing-box رسمی پشتیبانی نمی‌شود و در لیست با برچسب قرمز مشخص است.

## نکات فنی مهم
* برای کانفیگ‌های `hy2://` / `hysteria2://` که `pinSHA256` دارند: این تنظیم در فایل JSON هسته `sing-box` به‌طور مستقیم pin نمی‌شود؛ اگر `insecure` در لینک مشخص نشده باشد برای جلوگیری از خطای گواهی خودامضا با `insecure: true` ساخته می‌شود.
* تست پینگ داخل لیست سرورها از نوع TCP است، بنابراین برای پروتکل‌های UDP/QUIC (Hysteria2 / Hysteria / TUIC) به جای `Timeout` اشتباه، برچسب **`UDP`** نشان داده می‌شود و تأخیر واقعی بعد از اتصال از طریق `generate_204` اندازه‌گیری می‌شود.
* سازگاری دستگاه: اندروید **8.0 به بالا** (`minSdk = 26`) و پردازنده **`arm64-v8a`**.
* بیلد خودکار GitHub Actions هر سه فایل بومی `libxray.so`، `libsingbox.so` و `libhev-socks5-tunnel.so` را داخل APK قرار داده و بررسی می‌کند.
