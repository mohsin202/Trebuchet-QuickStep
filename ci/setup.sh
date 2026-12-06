#!/usr/bin/env bash
# Assembles everything the Trebuchet source needs that is not in this repository.
set -euxo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CI="$ROOT/ci"; D="$CI/deps"; G="$CI/gen"
rm -rf "$D" "$G"; mkdir -p "$D" "$G/java" "$G/aidl"
export GIT_LFS_SKIP_SMUDGE=1

sparse() {  # url branch dir paths...
  local url="$1" br="$2" dir="$3"; shift 3
  git clone --depth 1 --filter=blob:none --sparse ${br:+-b "$br"} "$url" "$dir"
  git -C "$dir" sparse-checkout set "$@"
}

# framework pieces: SystemUI shared library (+ plugin core), WindowManager shell aidl/util, parcelable declarations
sparse https://github.com/LineageOS/android_frameworks_base lineage-19.1 "$D/fb" \
  packages/SystemUI/shared packages/SystemUI/plugin_core libs/WindowManager/Shell core/java
# icon loader library
sparse https://github.com/LineageOS/android_frameworks_libs_systemui lineage-19.0 "$D/ls" iconloaderlib
# an android.jar that contains the hidden APIs
git clone --depth 1 --filter=blob:none --sparse https://github.com/Reginer/aosp-android-jar "$D/rj"
git -C "$D/rj" sparse-checkout set --no-cone /android-32/android.jar

SH="$D/fb/packages/SystemUI/shared/src"
PC="$D/fb/packages/SystemUI/plugin_core/src"
WM="$D/fb/libs/WindowManager/Shell/src"

python3 - "$G" "$SH" "$PC" "$WM" <<'PY'
import os, shutil, sys
g, sh, pc, wm = sys.argv[1:5]
def put(src_root, rel, kind):
    dst = os.path.join(g, 'aidl' if kind == 'aidl' else 'java', rel)
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    shutil.copy2(os.path.join(src_root, rel), dst)
for root_dir in (sh, pc, wm):
    for r, _, files in os.walk(root_dir):
        for f in files:
            rel = os.path.relpath(os.path.join(r, f), root_dir)
            if f.endswith('.aidl'):
                put(root_dir, rel, 'aidl')
            elif root_dir != wm and (f.endswith('.java') or f.endswith('.kt')):
                put(root_dir, rel, 'java')
            elif root_dir == wm and (rel.startswith('com/android/wm/shell/util/') and f.endswith('.java')
                                     or rel == 'com/android/wm/shell/common/split/SplitScreenConstants.java'):
                put(root_dir, rel, 'java')
PY

# the SDK jar with hidden APIs replaces the platform's android.jar
SDKM="$(ls "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"/cmdline-tools/*/bin/sdkmanager | head -1)"
(yes || true) | "$SDKM" --licenses >/dev/null 2>&1 || true
(yes || true) | "$SDKM" --install "platforms;android-32" "build-tools;32.0.0" >/dev/null || true
[ -f "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}/platforms/android-32/android.jar" ] || { echo "android-32 platform missing"; exit 1; }
PLAT="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/platforms/android-32"
cp "$D/rj/android-32/android.jar" "$PLAT/android.jar"

# parcelable declarations of hidden framework classes (the public framework.aidl lacks them)
mkdir -p "$G/aidl_core"
python3 - "$D/fb/core/java" "$PLAT/framework.aidl" "$G/aidl_core" <<'PY'
import os, re, sys
core, fw, out = sys.argv[1:4]
known = set(re.findall(r'^\s*parcelable\s+([\w.]+)', open(fw).read(), re.M))
n = 0
for root, _, files in os.walk(core):
    for f in files:
        if not f.endswith('.aidl'): continue
        p = os.path.join(root, f); t = open(p, errors='ignore').read()
        if re.search(r'\binterface\b', t) or not re.search(r'\bparcelable\b', t): continue
        rel = os.path.relpath(p, core)
        cls = rel[:-5].replace(os.sep, '.')
        if cls in known: continue
        dst = os.path.join(out, rel)
        if os.path.exists(dst): continue
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        open(dst, 'w').write(t); n += 1
print('parcelable declarations added:', n)
PY

# pull in only the staged parcelables that our aidl files actually need (transitively)
python3 - "$PLAT/framework.aidl" "$G/aidl" "$G/aidl_core" <<'PY'
import os, re, shutil, sys
fw, out, core = sys.argv[1:4]
known = set(re.findall(r'^\s*parcelable\s+([\w.]+)', open(fw).read(), re.M))
def imports(path):
    return re.findall(r'^\s*import\s+([\w.]+)\s*;', open(path, errors='ignore').read(), re.M)
queue = []
for root, _, files in os.walk(out):
    for f in files:
        if f.endswith('.aidl'):
            queue += imports(os.path.join(root, f))
seen = set(); added = 0; stubs = 0
while queue:
    cls = queue.pop()
    if cls in seen: continue
    seen.add(cls)
    rel = cls.replace('.', os.sep) + '.aidl'
    dst = os.path.join(out, rel)
    if os.path.exists(dst): continue
    src = os.path.join(core, rel)
    simple = cls.rsplit('.', 1)[-1]
    if os.path.exists(src):
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy(src, dst); added += 1
        queue += imports(dst)
    elif cls in known:
        continue
    elif cls.startswith(('android.', 'com.android.internal.')) and not re.match(r'^I[A-Z]', simple):
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        open(dst, 'w').write('package %s;\nparcelable %s;\n' % (cls.rsplit('.', 1)[0], simple))
        stubs += 1; print('stub parcelable:', cls)
print('core parcelables used:', added, 'stubs:', stubs)
PY
# iconloaderlib duplicates a dimen that Launcher3's own res defines; keep Launcher3's
sed -i '/name="profile_badge_size"/d' "$D/ls/iconloaderlib/res/values/dimens.xml"
# Kotlin 1.8 flags a redundant safe call as a type mismatch in the SystemUI flags helper
FM="$(find "$G/java" -name FlagManager.kt | head -1)"
[ -n "$FM" ] && sed -i 's/data?\.isEmpty()/data.isEmpty()/' "$FM"
# taskbar height: the private framework dimen id from the CI android.jar does not match the ROM's
# framework-res (it resolved to ~2px on the device), so use the stock value literally
sed -i 's|<dimen name="taskbar_size">@\*android:dimen/taskbar_frame_height</dimen>|<dimen name="taskbar_size">48dp</dimen>|' "$ROOT/quickstep/res/values/dimens.xml"
grep -n 'name="taskbar_size"' "$ROOT/quickstep/res/values/dimens.xml" || true

# --- compatibility patches (hidden APIs / library versions that differ in the CI jar) ---
python3 - "$ROOT" "$G/java" "$D/ls/iconloaderlib/src" <<'PY'
import os, re, sys
root, gen, icons = sys.argv[1:4]
def patch(path, pairs):
    t = open(path).read(); o = t
    for pat, rep in pairs:
        t, n = re.subn(pat, rep, t, flags=re.S)
        print(('patched ' if n else 'NOT FOUND ') + os.path.basename(path) + ': ' + pat[:40])
    if t != o: open(path, 'w').write(t)
patch(os.path.join(root, 'src/com/android/launcher3/icons/IconCache.java'),
      [(r'(mLauncherActivityInfoCachingLogic,)\s*c,', r'\1')])
patch(os.path.join(root, 'quickstep/src/com/android/quickstep/QuickstepProcessInitializer.java'),
      [(r'ImageDecoder\.setDefaultProcessListener\(\s*new LauncherProcessImageListener\(maxMemoryBytes, allowedMimeTypes\)\);',
        '// setDefaultProcessListener is a hidden API missing from the CI jar')])
patch(os.path.join(root, 'quickstep/src/com/android/launcher3/uioverrides/QuickstepInteractionHandler.java'),
      [(r'getRemoteAnimationAdapter\(\),\s*launchCookie\)', 'getRemoteAnimationAdapter())')])
# the taskbar height must come from the ROM's own framework-res (resource ids differ per build): look it up by name
patch(os.path.join(root, 'src/com/android/launcher3/DeviceProfile.java'),
      [(r'taskbarSize = res\.getDimensionPixelSize\(R\.dimen\.taskbar_size\);',
        'android.content.res.Resources sys = android.content.res.Resources.getSystem(); '
        'int tbId = sys.getIdentifier("taskbar_frame_height", "dimen", "android"); '
        'int tbPx = tbId != 0 ? sys.getDimensionPixelSize(tbId) : 0; '
        'taskbarSize = tbPx >= res.getDisplayMetrics().density * 24 ? tbPx '
        ': res.getDimensionPixelSize(R.dimen.taskbar_size);')])
for r, _, fs in os.walk(gen):
    for f in fs:
        p = os.path.join(r, f)
        if f == 'RotationButtonController.java':
            patch(p, [(r'RotationPolicy\.getNaturalRotation\(\)', '0')])
        if f == 'PluginManagerImpl.java':
            patch(p, [(r'Thread\.setUncaughtExceptionPreHandler\([^;]*\);', '')])
# iconloaderlib uses its own R; our app's R lives in com.android.launcher3
for r, _, fs in os.walk(icons):
    for f in fs:
        if not f.endswith('.java'): continue
        p = os.path.join(r, f); t = open(p).read()
        if re.search(r'(?<![\w.])R\.(string|attr|drawable|dimen|color|integer|array|bool|id)\b', t) \
                and 'import com.android.launcher3.R;' not in t:
            t = re.sub(r'^(package [^;]+;)', r'\1\n\nimport com.android.launcher3.R;', t, count=1, flags=re.M)
            open(p, 'w').write(t); print('R import added:', f)
PY
echo "setup done"
