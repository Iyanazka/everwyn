#!/bin/bash
# Hanya versi terbaru yang tampil: rilis lama menjadi draf (hanya pemilik repo yang bisa membukanya), tag dan cabang lama dihapus.
# Jalankan di GitHub Codespaces repo ini: bash tools/bersihkan.sh        Lihat dulu tanpa mengubah apa pun: bash tools/bersihkan.sh coba
set -euo pipefail; R=repos/Iyanazka/everwyn; coba=${1:-}
N=$(gh api $R/releases/latest -q .tag_name); M=$(gh api $R/git/ref/heads/main -q .object.sha)
[[ "$N" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ && "$M" =~ ^[0-9a-f]{40}$ ]] || { echo "Versi terbaru tidak terbaca, jadi tidak ada yang diubah."; exit 1; }
echo "Yang tetap tampil: $N"; ubah() { if [ "$coba" = coba ]; then echo "  (coba) $1"; else shift; "$@" >/dev/null; fi; }
gh api --paginate "$R/releases?per_page=100" -q ".[]|select(.draft|not)|select(.tag_name!=\"$N\")|\"\(.id) \(.tag_name)\"" | while read -r i t; do ubah "sembunyikan rilis $t" gh api -X PATCH "$R/releases/$i" -F draft=true </dev/null; [ "$coba" = coba ] || echo "rilis $t disembunyikan"; done
ubah "tag $N menunjuk ke isi terbaru" gh api -X PATCH "$R/git/refs/tags/$N" -f sha="$M" -F force=true
T=$(gh api --paginate "$R/tags?per_page=100" -q ".[]|.name|select(.!=\"$N\")")
for t in $T; do ubah "hapus tag $t" gh api -X DELETE "$R/git/refs/tags/$t"; done
for b in probe probe-result; do if gh api "$R/git/ref/heads/$b" >/dev/null 2>&1; then ubah "hapus cabang $b" gh api -X DELETE "$R/git/refs/heads/$b"; fi; done
[ "$coba" = coba ] && echo "Belum ada yang diubah." || echo "Selesai. Hanya $N yang tampil."
