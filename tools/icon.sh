#!/bin/bash
# Puts the icon from the admin page into the app before it is built. The repository variables hold where it is:
#   APP_ICON       https://.../aset/<sha256>.png, or "none" for the icon that is in this repository
#   APP_ICON_TONE  the colour around it, for phones that cut icons into circles
# The name of the file is its SHA-256, so a picture that was changed on the way is refused.
set -e; [ -z "$APP_ICON" ] || [ "$APP_ICON" = none ] && { echo "The app's own icon"; exit 0; }
R=${1:-app/src/main/res}; T=$(mktemp -d); N=$(basename "${APP_ICON%%\?*}"); H=${N%%.*}
[[ "$APP_ICON" =~ ^https:// ]] && [[ "$H" =~ ^[a-f0-9]{64}$ ]] || { echo "::error::APP_ICON harus alamat https ke ikon di ArenHost, atau none"; exit 1; }
curl -fsSL --proto '=https' --retry 4 --max-time 60 --max-filesize 8000000 -o "$T/icon" "$APP_ICON" || { echo "::error::Ikon tidak bisa diunduh dari ArenHost. Coba lagi, atau isi variabel APP_ICON dengan none."; exit 1; }
echo "$H  $T/icon" | sha256sum -c - || { echo "::error::Ikon berubah di jalan, jadi tidak dipakai."; exit 1; }
[[ "$APP_ICON_TONE" =~ ^#[0-9a-fA-F]{6}$ ]] || APP_ICON_TONE='#221a36'
IM=$(command -v magick || command -v convert || true); [ -n "$IM" ] || { sudo apt-get update -qq && sudo apt-get install -y -qq imagemagick; IM=$(command -v magick || command -v convert); }
for s in mdpi:48 hdpi:72 xhdpi:96 xxhdpi:144 xxxhdpi:192; do "$IM" "$T/icon" -resize "${s#*:}x${s#*:}!" -strip "PNG32:$R/mipmap-${s%:*}/ic_launcher.png"; done
# Newer phones cut their own shape out of two layers of 108 dp and show the middle 72: the picture fills that and a little more.
"$IM" -size 432x432 "xc:$APP_ICON_TONE" -strip "PNG32:$R/drawable-nodpi/ic_fire.png"
"$IM" "$T/icon" -resize '312x312!' -background none -gravity center -extent 432x432 -strip "PNG32:$R/drawable-nodpi/ic_hero.png"
rm -r "$T"; echo "The icon from the admin page: $H"
