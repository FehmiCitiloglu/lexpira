#!/usr/bin/env bash
set -euo pipefail

# Samsung tablet's usual Wi-Fi address; override with TABLET_IP or IP:PORT.
tablet_ip="${TABLET_IP:-192.168.1.22}"
tablet_serial="${TABLET_SERIAL:-R52XA02NSFK}"
project_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

usage() {
    cat <<'EOF'
Kullanım:
  ./tools/connect-tablet.sh                       # portu otomatik bul ve bağlan
  ./tools/connect-tablet.sh --install             # bul, debug APK derle ve tablete yükle
  ./tools/connect-tablet.sh --install --watch     # bir kez yükle, bağlantıyı takip et
  ./tools/connect-tablet.sh --watch               # açık kaldığı sürece yeniden bağlan
  ./tools/connect-tablet.sh PORT
  ./tools/connect-tablet.sh IP:PORT
  ./tools/connect-tablet.sh --pair IP:ESLEME_PORTU

PORT: Tablette Kablosuz hata ayıklama ana ekranındaki bağlantı noktası.
Varsayılan IP: 192.168.1.22 (TABLET_IP ile değiştirilebilir).
Otomatik keşif, eşlenmiş Samsung tabletin mDNS yayınına bakar.
TABLET_SERIAL ile farklı bir cihaz seri numarası seçilebilir.
--watch ön planda çalışır; Ctrl+C ile durdurulur.
--install :app:assembleDebug çalıştırır ve APK’yı yalnızca seçilen tablete yükler.
--install ile --watch birlikteyse derleme/yükleme bir kez yapılır.
Flag’ler PORT veya IP:PORT ile birlikte de kullanılabilir.

Mac eşlenen cihazlarda yoksa önce --pair kullan. Eşleme kodunu ADB sorar;
ardından ana ekrandaki bağlantı noktasıyla bu dosyayı yeniden çalıştır.
EOF
}

fail() {
    printf 'Hata: %s\n' "$*" >&2
    exit 1
}

mode=auto
watch=false
install=false
address=''
while (( $# > 0 )); do
    case "$1" in
        -h|--help) usage; exit 0 ;;
        --pair) mode=pair ;;
        --watch) watch=true ;;
        --install) install=true ;;
        --auto) ;;
        -*) printf 'Bilinmeyen seçenek: %s\n' "$1" >&2; usage >&2; exit 2 ;;
        *)
            if [[ -n "$address" ]]; then usage >&2; exit 2; fi
            address="$1"
            ;;
    esac
    shift
done
if [[ "$mode" == pair && ( "$watch" == true || "$install" == true ) ]]; then
    fail '--pair, --install veya --watch ile birlikte kullanılamaz. Önce eşle, sonra yükle.'
fi
if [[ -n "$address" && "$mode" != pair ]]; then mode=connect; fi
if [[ -z "$address" && "$mode" == pair ]]; then
    read -r -p 'Eşleme penceresindeki IP:port: ' address || exit 2
fi

set_endpoint() {
    local address="$1" port octet octet1 octet2 octet3 octet4
    if [[ "$address" == *:* ]]; then
        tablet_ip="${address%:*}"
        port="${address##*:}"
    else
        port="$address"
    fi
    [[ "$tablet_ip" =~ ^([0-9]{1,3}\.){3}[0-9]{1,3}$ ]] || fail 'Geçerli bir IPv4 adresi gir.'
    IFS=. read -r octet1 octet2 octet3 octet4 <<< "$tablet_ip"
    for octet in "$octet1" "$octet2" "$octet3" "$octet4"; do
        (( 10#$octet <= 255 )) || fail 'IP adresinin her bölümü 0–255 arasında olmalı.'
    done
    [[ "$port" =~ ^[0-9]{1,5}$ ]] || fail 'Port 1–65535 arasında bir sayı olmalı.'
    port=$((10#$port))
    (( port >= 1 && port <= 65535 )) || fail 'Port 1–65535 arasında olmalı.'
    endpoint="$tablet_ip:$port"
}
[[ "$tablet_serial" =~ ^[a-zA-Z0-9_-]+$ ]] || fail 'Geçersiz TABLET_SERIAL.'
if [[ "$mode" != auto ]]; then set_endpoint "$address"; fi

# Prefer this project's SDK, rather than Unity's SDK on PATH.
adb="${ADB:-}"
if [[ -n "$adb" ]]; then
    [[ -x "$adb" ]] || fail "ADB çalıştırılabilir bir dosya olmalı: $adb"
else
    project_sdk=''
    if [[ -f "$project_dir/local.properties" ]]; then
        project_sdk="$(sed -n 's/^sdk\.dir=//p' "$project_dir/local.properties" | tr -d '\r')"
    fi
    for sdk in "$project_sdk" "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Library/Android/sdk"; do
        if [[ -n "$sdk" && -x "$sdk/platform-tools/adb" ]]; then
            adb="$sdk/platform-tools/adb"
            break
        fi
    done
    if [[ -z "$adb" ]]; then
        adb="$(command -v adb || true)"
    fi
    [[ -n "$adb" ]] || fail 'ADB bulunamadı. Android Studio SDK Manager’dan Android SDK Platform-Tools kur.'
fi

printf 'ADB: %s\n' "$adb"
if [[ "$mode" == pair ]]; then
    printf '%s için tabletteki 6 haneli eşleme kodunu gir.\n' "$endpoint"
    "$adb" pair "$endpoint"
    printf '\nŞimdi ana ekrandaki bağlantı portuyla çalıştır:\n  %s BAGLANTI_PORTU\n' "$0"
    exit 0
fi

online_tablet() {
    "$adb" devices -l 2>/dev/null | awk -v prefix="adb-$tablet_serial-" '
        $2 == "device" && index($1, prefix) == 1 { print $1; exit }'
}

connected_serial=''
connect_endpoint() {
    local state service serial
    printf 'Tablete bağlanılıyor: %s\n' "$endpoint"
    "$adb" connect "$endpoint" || true
    state="$("$adb" -s "$endpoint" get-state 2>/dev/null || true)"
    if [[ "$state" == device ]]; then connected_serial="$endpoint"; return 0; fi
    # ADB may keep the existing mDNS transport instead of creating an IP transport.
    service="$("$adb" mdns services 2>/dev/null | awk -v target="$endpoint" '
        { for (i=2; i<NF; i++) if ($i == "_adb-tls-connect._tcp" && $(i+1) == target) {
            name=$1; for (j=2; j<i; j++) name=name " " $j; print name; exit
        } }' || true)"
    if [[ -z "$service" ]]; then return 1; fi
    serial="$service._adb-tls-connect._tcp"
    state="$("$adb" -s "$serial" get-state 2>/dev/null || true)"
    if [[ "$state" == device ]]; then connected_serial="$serial"; return 0; fi
    return 1
}

auto_connect() {
    local serial found attempt
    serial="$(online_tablet || true)"
    if [[ -n "$serial" ]]; then connected_serial="$serial"; return 0; fi
    for attempt in 1 2 3 4 5; do
        found="$("$adb" mdns services 2>/dev/null | awk -v prefix="adb-$tablet_serial-" '
            index($1, prefix) == 1 {
                for (i=2; i<NF; i++) if ($i == "_adb-tls-connect._tcp") { print $(i+1); exit }
            }' || true)"
        if [[ -n "$found" ]]; then
            set_endpoint "$found"
            connect_endpoint
            return $?
        fi
        sleep 1
    done
    return 1
}

recovery_attempted=false
recover_idle_server() {
    if [[ "$recovery_attempted" == true ]]; then return 1; fi
    recovery_attempted=true
    local devices
    devices="$("$adb" devices -l)" || return 1
    if printf '%s\n' "$devices" | awk '$2 == "device" { online=1 } END { exit !online }'; then
        printf 'Başka bir bağlı cihaz var; ADB yeniden başlatılmadı.\n' >&2
        return 1
    fi
    printf 'Bağlı cihaz yok; takılmış olabilecek ADB keşfi bir kez yenileniyor…\n'
    "$adb" kill-server || return 1
    ADB_MDNS=1 ADB_MDNS_AUTO_CONNECT=adb-tls-connect "$adb" start-server
}

verify_install_target() {
    local actual_serial
    actual_serial="$("$adb" -s "$connected_serial" shell getprop ro.serialno | tr -d '\r\n')" || fail 'Tabletin kimliği doğrulanamadı.'
    [[ "$actual_serial" == "$tablet_serial" ]] || fail "Yükleme durduruldu: beklenen tablet $tablet_serial, bulunan ${actual_serial:-bilinmiyor}. Başka tablet için TABLET_SERIAL ayarla."
}

install_debug() {
    local apk state
    verify_install_target
    if [[ -z "${JAVA_HOME:-}" && -x '/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/java' ]]; then
        export JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
    fi
    printf '\nDebug APK derleniyor…\n'
    if ! (cd "$project_dir" && ./gradlew :app:assembleDebug --console=plain); then
        fail 'Derleme başarısız. Tablete APK yüklenmedi.'
    fi
    apk="$project_dir/app/build/outputs/apk/debug/app-debug.apk"
    [[ -f "$apk" ]] || fail "Derleme sonrasında debug APK bulunamadı: $apk"
    state="$("$adb" -s "$connected_serial" get-state 2>/dev/null || true)"
    if [[ "$state" != device ]]; then
        printf 'Derleme sırasında bağlantı koptu; tablet yeniden aranıyor…\n'
        if ! auto_connect; then fail 'Tablet yeniden bulunamadı. --install ile tekrar dene.'; fi
    fi
    verify_install_target
    printf '\nAPK tablete yükleniyor: %s\n' "$connected_serial"
    if ! "$adb" -s "$connected_serial" install -r "$apk"; then
        fail 'APK yüklenemedi. Yukarıdaki ADB hatasını kontrol et.'
    fi
    printf '\nTomevo debug sürümü tablete yüklendi.\n'
}

reported_connected=false
while :; do
    connected=false
    if [[ "$mode" == auto ]]; then
        if auto_connect; then connected=true; fi
    elif connect_endpoint; then
        connected=true
    fi
    if [[ "$connected" == false ]] && recover_idle_server; then
        if [[ "$mode" == auto ]]; then
            if auto_connect; then connected=true; fi
        elif connect_endpoint; then
            connected=true
        fi
    fi
    if [[ "$connected" == true ]]; then
        if [[ "$reported_connected" == false ]]; then
            printf '\nTablet bağlı ve hazır. Android Studio’da tableti seçip Run’a basabilirsin.\n'
            "$adb" devices -l
        fi
        reported_connected=true
        if [[ "$install" == true ]]; then
            install_debug
            install=false
        fi
        if [[ "$watch" == false ]]; then exit 0; fi
    else
        reported_connected=false
        printf 'Tablet bulunamadı veya bağlantı kurulamadı.\n' >&2
        if [[ "$watch" == false ]]; then
            cat >&2 <<'EOF'
Tablette Kablosuz hata ayıklamayı kapatıp aç ve ekranı açık tut.
Mac ve tablet aynı Wi-Fi’da olsun. Mac eşlenen cihazlarda varsa tekrar eşleme gerekmez.
mDNS yayını gelmiyorsa ana ekrandaki güncel portu elle verebilirsin.
Doğru IP:port ile de “No route to host” varsa ağ/yerel erişim sorunu sürüyor;
başka bir Wi-Fi ağı veya USB bağlantısı kullanarak ayrıştır.
EOF
            exit 1
        fi
    fi
    sleep 5
done
