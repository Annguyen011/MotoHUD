import csv, json, pathlib, struct, subprocess, sys, tempfile, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"scripts"))
from font_asset import generate, FACES
from prepare_local import git_hash

class PortTests(unittest.TestCase):
    def test_touch_input_hal_048(self):
        # Host cargo tests skip the ESP-IDF device module.
        main=(ROOT/"firmware/src/main.rs").read_text()
        self.assertRegex(main, r"PinDriver::input\(\s*pins\.gpio48\s*,\s*Pull::Up\s*\)")
        self.assertNotIn(".set_pull(", main)

    def test_partition_layout(self):
        raw=(ROOT/"firmware/partitions.csv").read_text().splitlines()
        parts={}
        prev=0x9000
        for row in csv.reader(x for x in raw if not x.startswith("#")):
            name,ty,st,offset,size=map(str.strip,row)
            start,n=int(offset,16),int(size,16)
            self.assertGreaterEqual(start,prev)
            self.assertEqual(start%4096,0); self.assertEqual(n%4096,0)
            if ty=="app": self.assertEqual(start%65536,0)
            parts[name]=(start,n);prev=start+n
        self.assertEqual(parts['nvs'],(0x9000,0x6000))
        self.assertEqual(parts['phy_init'],(0xf000,0x1000))
        self.assertEqual(parts['app0'][1],parts['app1'][1])
        self.assertLessEqual(prev,16*1024*1024)

    def test_online_maps_only(self):
        manifest=json.loads((ROOT/"scripts/upstream-assets.json").read_text())
        self.assertFalse(any(item["path"].endswith(".wdh") for item in manifest["files"]))
        self.assertNotIn('source_root/assets',(ROOT/"android/build-apk.sh").read_text())
        service=(ROOT/"android/app/src/main/java/vn/waydial/app/NavigationService.java").read_text()
        self.assertNotIn("OfflineRoad",service)
        self.assertIn("DriveApi.route",service)

    def test_asset_manifest(self):
        m=json.loads((ROOT/"scripts/upstream-assets.json").read_text())
        self.assertEqual(len(m["commit"]),40)
        self.assertEqual(len(m["files"]),len({f["path"] for f in m["files"]}))
        for f in m["files"]:
            self.assertRegex(f["sha"],r"^[0-9a-f]{40}$")
            self.assertGreater(f["size"],0)
            self.assertFalse(".." in pathlib.PurePosixPath(f["path"]).parts)
        self.assertEqual(git_hash(b""),"e69de29bb2d1d6434b8b29ae775ad8c2e48c5391")

    def test_open_font_abi(self):
        font=next((p for p in [pathlib.Path("/usr/share/fonts/dejavu-sans-fonts/DejaVuSans-Bold.ttf"),pathlib.Path("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf")] if p.exists()),None)
        self.assertIsNotNone(font)
        with tempfile.TemporaryDirectory() as d:
            path=pathlib.Path(d)/"font.dat";generate(str(font),path)
            data=path.read_bytes();self.assertEqual(data[0],len(FACES))
            for i,(_,chars) in enumerate(FACES):
                count,line,_,offset=struct.unpack_from("<HBBI",data,1+i*8)
                self.assertEqual(count,len(set(chars)))
                prev=-1; codes=set()
                for k in range(count):
                    c,w,h,left,top,adv,_,ptr=struct.unpack_from("<HBBbBBBI",data,offset+12*k)
                    self.assertGreater(c,prev);prev=c;codes.add(chr(c))
                    self.assertLessEqual(ptr+w*h,len(data))
                self.assertEqual(codes,set(chars))
if __name__=="__main__": unittest.main()
