#!/usr/bin/env python3
"""Draws every picture of the logo anew: the app's icons and start picture, and icon.svg of the website and the console.

Needs the headless browser of Playwright (`npx playwright install chromium-headless-shell`). Run it from anywhere, then
look at `git diff --stat`: without a change here nothing changes.
"""
import glob, os, subprocess, tempfile
R=os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))); M=R+'/condo-mobile/assets/'
TMP=tempfile.mkdtemp()
B=sorted(glob.glob(os.path.expanduser('~/Library/Caches/ms-playwright/chromium_headless_shell-*/*/chrome-headless-shell')))[-1]
C='M124.3 61.8C107.6 46.2 83.3 47.3 66.6 60.6C45.6 77.3 45.6 109.4 64.4 127.1C81 143.8 107.6 144.9 124.3 128.3'
CAR='M114.3 90.6L118.7 82.8C119.5 81.3 120.9 80.6 123.2 80.6H134.2C136.5 80.6 138.3 81.7 139.8 83.9L144.2 90.6H146.4C149.4 90.6 150.9 92 150.9 95V100.5C150.9 102.8 149.8 103.9 147.5 103.9H114.3C112.1 103.9 111 102.8 111 100.5V95C111 92.8 112.1 91.3 114.3 90.6ZM119.8 90.6H138.7L135.3 86.1C134.6 85.4 133.5 85 132 85H124.3C123.5 85 122.8 85.8 122 87.2L119.8 90.6Z'
def svg(vb, car='#f5a623', tile=None, r=0):
    t = f'<rect width="190" height="190" rx="{r}" fill="{tile}"/>' if tile else ''
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}">{t}<path d="{C}" fill="none" stroke="#fff" stroke-width="22.6" stroke-linecap="round"/>'
            f'<path d="{CAR}" fill="{car}" fill-rule="evenodd"/><circle cx="119.8" cy="103.9" r="4.4" fill="#fff"/><circle cx="142" cy="103.9" r="4.4" fill="#fff"/></svg>')
def png(out, size, s, alpha=True):
    page=os.path.join(TMP,'t.html'); open(page,'w').write(f'<style>*{{margin:0}}svg{{display:block;width:{size}px;height:{size}px}}</style>'+s)
    bg=['--default-background-color=00000000'] if alpha else []
    subprocess.run([B,'--headless','--hide-scrollbars',*bg,f'--window-size={size},{size}','--screenshot='+out,'file://'+page],check=True,capture_output=True)
T='#0d7377'; full='0 0 190 190'; adaptive='-47.5 -47.5 285 285'; bare='35 35 120 120'; start='28.5 28.5 133 133'
png(M+'images/icon.png',1024,svg(full,tile=T),alpha=False)
png(M+'expo.icon/Assets/logo.png',1024,svg(full))
png(M+'images/android-icon-foreground.png',1024,svg(adaptive))
png(M+'images/android-icon-monochrome.png',1024,svg(adaptive,car='#fff'))
png(M+'images/notification-icon.png',96,svg('29 29 132 132',car='#fff'))
png(M+'images/splash-icon.png',672,svg(start))
png(M+'images/favicon.png',48,svg(full,tile=T,r=42.5))
png(M+'images/logo@2x.png',80,svg(bare)); png(M+'images/logo@3x.png',120,svg(bare))
open(R+'/condo-website/app/icon.svg','w').write(svg(full,tile=T,r=42.5)+'\n')
open(R+'/condo-admin/app/icon.svg','w').write(svg(full,tile=T,r=42.5)+'\n')
