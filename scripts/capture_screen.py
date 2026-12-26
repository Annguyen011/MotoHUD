#!/usr/bin/env python3
"""Optional Fedora BLE screenshot diagnostic. Disconnect phone before running."""
import argparse, asyncio, struct, zlib, time
from pathlib import Path
SERVICE="5a7e1000-2b2f-4f66-9f9a-5c0f8e1a2b3c"
CHAR="5a7e1001-2b2f-4f66-9f9a-5c0f8e1a2b3c"
def frame(t,p):return struct.pack("<BBBH",0xaa,0x55,t,len(p))+p
def unpack(data,width,height):
    assert (width,height) in ((172,320),(320,172))
    pixels=[];i=0
    while i<len(data):
        token=data[i];i+=1;n=(token&127)+1
        size=2 if token&128 else 2*n
        if i+size>len(data) or len(pixels)+n>width*height:raise ValueError("Malformed pixel stream")
        vals=struct.unpack_from("<"+"H"*(size//2),data,i);i+=size
        pixels.extend(vals*n if token&128 else vals)
    if len(pixels)!=width*height:raise ValueError("Incomplete screen")
    return pixels
def png(width,height,data,path):
    px=unpack(data,width,height);scan=bytearray()
    for y in range(height):
        scan.append(0)
        for c in px[y*width:(y+1)*width]:
            r=(c>>11)&31;g=(c>>5)&63;b=c&31
            scan.extend(((r<<3)|(r>>2),(g<<2)|(g>>4),(b<<3)|(b>>2)))
    def chunk(tag,p):
        return struct.pack(">I",len(p))+tag+p+struct.pack(">I",zlib.crc32(tag+p)&0xffffffff)
    path.write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">2I5B",width,height,8,2,0,0,0))+
        chunk(b"IDAT",zlib.compress(scan))+chunk(b"IEND",b""))
async def main(a):
    from bleak import BleakClient,BleakScanner
    d=await BleakScanner.find_device_by_filter(lambda d,adv:
        d.address.upper()==a.address.upper() if a.address else
        "NAV-OSM" in (adv.local_name or d.name or "") or SERVICE in adv.service_uuids,timeout=20)
    if not d:raise RuntimeError("Khong tim thay NAV-OSM")
    async with BleakClient(d,timeout=20) as c:
        # Use the public reported MTU; BlueZ may report 23 until a write
        # negotiates a larger value, in which case diagnostics are slower.
        limit=max(20,min(244,c.mtu_size-3))
        ident=int(time.time())&65535
        await c.write_gatt_char(CHAR,frame(13,struct.pack("<BHH",1,ident,limit)),response=True)
        buf=bytearray();size=None;deadline=time.monotonic()+180;last=-1
        try:
            while time.monotonic()<deadline:
                v=bytes(await asyncio.wait_for(c.read_gatt_char(CHAR),timeout=7))
                if len(v)<6 or v[:3]!=b"MH\x01" or struct.unpack_from("<H",v,4)[0]!=ident:
                    raise RuntimeError("Firmware khong ho tro chup anh v2.2 / sai phien chup")
                kind=v[3]
                if kind==0:await asyncio.sleep(.12);continue
                if kind==1:
                    if len(v)!=18 or size is not None:raise ValueError("Invalid header")
                    w,h,size,crc=struct.unpack_from("<HHII",v,6)
                    if (w,h) not in ((172,320),(320,172)) or not 0<size<=w*h*3:raise ValueError("Invalid size")
                    print("Screen",w,h,"bytes",size,"MTU payload",limit,flush=True)
                elif kind==2:
                    if size is None or len(v)<=10 or struct.unpack_from("<I",v,6)[0]!=len(buf):raise ValueError("Invalid offset")
                    buf.extend(v[10:])
                    if len(buf)>size:raise ValueError("Invalid length")
                    pc=len(buf)*100//size
                    if pc//10>last:print(f"{pc}%",flush=True);last=pc//10
                    if len(buf)==size:
                        if zlib.crc32(buf)&0xffffffff!=crc:raise ValueError("CRC mismatch")
                        png(w,h,buf,a.output);print("[OK]",a.output.resolve());return
                else:raise RuntimeError("ESP32 screenshot error "+str(kind))
            raise TimeoutError("Screenshot timed out")
        finally:
            try:await c.write_gatt_char(CHAR,frame(13,struct.pack("<BH",2,ident)),response=True)
            except Exception:pass
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--address");p.add_argument("--output",type=Path,default=Path.home()/"Downloads"/"MotoHUD-ESP.png")
    asyncio.run(main(p.parse_args()))
