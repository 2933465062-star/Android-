"""Procedural fluorescence illustration. No patient images or third-party assets."""
from pathlib import Path
import numpy as np
from PIL import Image,ImageFilter

out=Path(__file__).resolve().parents[1]/"app/src/main/assets"
rng=np.random.default_rng(10)
w,h=1280,960
y,x=np.mgrid[:h,:w]
noise=rng.normal(0,1,(h,w))
def field(size):
    return np.array(Image.fromarray(rng.normal(size=(size,size)).astype("f")).resize((w,h),Image.Resampling.BICUBIC))
grain=field(60)
light=field(6)*0.7+field(14)*0.36+grain*0.09+noise*0.09
rgb=np.stack((14+light*4,28+light*8,53+light*10),axis=-1)
for i in range(135):
    cx,cy=rng.uniform(0,w),rng.uniform(0,h)
    r=rng.uniform(12,100)
    sx=slice(max(0,int(cx-2*r)),int(cx+2*r))
    sy=slice(max(0,int(cy-2*r)),int(cy+2*r))
    a=((x[sy,sx]-cx)**2+(y[sy,sx]-cy)**2)**.5/r
    rgb[sy,sx]+=np.exp(-a*a*1.8)[:,:,None]*rng.uniform(.05,.7)*[8,45,52]
for i,(cx,cy,r,hot) in enumerate([(13,750,168,0),(42,60,116,0),(244,286,122,0),(455,3,139,0),(755,92,117,0),(1205,130,177,0),(1080,859,115,0),(305,870,90,0),(754,954,144,0),(1228,528,110,0),(570,470,219,1),(928,333,102,1),(249,645,85,1),(931,655,63,0)]):
    a,b=(x-cx)/r,(y-cy)/r
    t=np.arctan2(b,a)
    d=(a*a+b*b)**.5*(1+.058*np.cos(3*t+i)+.05*np.sin(2*t+i)+.02*np.sin(9*t)+.01*grain+.006*noise)
    rim=np.exp(-((d-.94)/.048)**2)
    core=np.clip(1-d**2,0,1)**.3
    g=np.exp(-((d-.84)/.32)**2)
    flicker=np.maximum(0,.92+.24*grain+.16*noise+.32*np.sin(t*33+grain+5*d)*rim)
    pulse=(.58*core+.59*rim+.28*g)*flicker
    dot=((a+.15)**2+(b+.08)**2)**.5+.02*grain
    pulse*=1-.55*np.exp(-(dot/.38)**4)
    pulse+=.38*np.exp(-((dot-.38)/.05)**2)
    rgb+=pulse[:,:,None]*np.array([255,81,30] if hot else [33,120,150])
    rgb+=np.exp(-((d-.97)/.02)**2)[:,:,None]*[62,74,68]
for i in range(3600):
    cx,cy=rng.integers(7,w-7),rng.integers(7,h-7)
    tile=rgb[cy-6:cy+7,cx-6:cx+7]
    yy,xx=np.mgrid[-6:7,-6:7]
    tile+=np.exp(-(xx*xx+yy*yy)/rng.uniform(1,8))[:,:,None]*rng.uniform(.12,1.2)*([110,85,45] if tile[6,6,0]>90 else [45,84,110])
im=Image.fromarray(np.clip(rgb,0,255).astype("uint8")).filter(ImageFilter.GaussianBlur(.8))
im.save(out/"sample.jpg",quality=92)
