import sys
import zipfile

apk, dex_path, xposed_init_path = sys.argv[1:4]

with zipfile.ZipFile(apk, "a", compression=zipfile.ZIP_DEFLATED) as z:
    z.write(dex_path, "classes.dex")
    z.write(xposed_init_path, "assets/xposed_init")

print("added classes.dex and assets/xposed_init to", apk)
