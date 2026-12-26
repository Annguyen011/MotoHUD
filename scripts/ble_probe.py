#!/usr/bin/env python3
"""Test NAV-OSM BLE independently of Android. No pairing or firmware writes.
--demo sends only a clearly labeled, synthetic route to the display.
"""
import argparse, asyncio, struct, sys
from bleak import BleakClient,BleakScanner

SERVICE="5a7e1000-2b2f-4f66-9f9a-5c0f8e1a2b3c"
CHAR="5a7e1001-2b2f-4f66-9f9a-5c0f8e1a2b3c"
POINTS=[(10.771859,106.698163),(10.771859,106.6992),(10.771859,106.7000),
        (10.7710,106.7000)]
def frame(t,p): return struct.pack("<BBBH",0xaa,0x55,t,len(p))+p
def route():
    la,lo=POINTS[0]
    payload=struct.pack("<BHii",13,len(POINTS),round(la*1e7),round(lo*1e7))
    for a,b in zip(POINTS,POINTS[1:]):
        payload+=struct.pack("<hh",round((b[0]-a[0])*1e5),round((b[1]-a[1])*1e5))
    return frame(1,payload)
async def main(args):
    print("===== SCAN BLE (tat Bluetooth dien thoai truoc) =====",flush=True)
    def matches(d,a):
        if args.address:return d.address.upper()==args.address.upper()
        return "NAV-OSM" in (a.local_name or d.name or "").upper() or SERVICE in a.service_uuids
    dev=await BleakScanner.find_device_by_filter(matches,timeout=15)
    if dev is None:
        raise RuntimeError("SCAN FAIL: NAV-OSM khong quang ba. Power-cycle va kiem tra Serial Monitor.")
    print("[OK] Scan:",dev.name,dev.address,flush=True)
    print("===== KET NOI GATT =====",flush=True)
    async with BleakClient(dev,timeout=20) as client:
        print("[OK] GATT connected:",client.is_connected,flush=True)
        c=client.services.get_characteristic(CHAR)
        if c is None:raise RuntimeError("Service/characteristic NAV-OSM khong ton tai")
        print("[OK] Service + characteristic found:",c.properties,flush=True)
        if "read" in c.properties:
            v=await client.read_gatt_char(c)
            print("[OK] Read:",v[:70],flush=True)
        if args.demo:
            print("===== DEMO 20 GIAY: KHONG PHAI DAN DUONG THAT =====",flush=True)
            async def send(p):
                for i in range(0,len(p),20):
                    await client.write_gatt_char(c,p[i:i+20],response="write" in c.properties)
                    await asyncio.sleep(.04)
            await send(frame(11,b"\x01"))
            await send(route())
            street=b"MO PHONG"
            for _ in range(20):
                la,lo=POINTS[0]
                await send(frame(2,struct.pack("<iiBHB",round(la*1e7),round(lo*1e7),29,90,0)))
                await send(frame(3,struct.pack("<HBB",261,2,len(street))+street))
                await asyncio.sleep(.9)
            await send(frame(11,b"\x00"))
        print("[OK] BLE test complete; closing connection",flush=True)
    print("[OK] Da ngat BLE Fedora. Bat Bluetooth dien thoai de thu app.",flush=True)
if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("--address")
    p.add_argument("--demo",action="store_true")
    args=p.parse_args()
    try:asyncio.run(main(args))
    except KeyboardInterrupt:pass
    except Exception as e:
        print("[LOI]",type(e).__name__,e,file=sys.stderr)
        sys.exit(1)
