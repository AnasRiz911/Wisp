# Opens the menu by tapping the three-dot icon (right edge of the toolbar), then captures it.
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
xy=$(adb shell cat /sdcard/ui.xml | python3 -c '
import re,sys
for n in re.findall(r"<node [^>]*>", sys.stdin.read()):
    if "content-desc=\"Menu\"" in n:
        a,b,c,d = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", n).groups())
        print((a+c)//2, (b+d)//2); break
')
[ -n "$xy" ] && adb shell input tap $xy || echo "menu icon not found" >> test/errors.txt
sleep 4
adb exec-out screencap -p > docs/images/menu.png
