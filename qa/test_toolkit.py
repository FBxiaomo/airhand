"""Integrity and selector unit tests only: not a native UI/rendering test."""
import io,json,os,struct,subprocess,sys,tempfile,unittest,zlib
from pathlib import Path
from evidence import png_info,start,capture,finish,safe_name
from android_capture import locate,rect,immersive_tip
def sample_png():
    def chunk(kind,data):
        return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data)&0xffffffff)
    # Real PNG encoder, synthetic solid-color test data, never a UI screenshot.
    return b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",64,64,8,2,0,0,0))+chunk(b"IDAT",zlib.compress((b"\x00"+b"\xaa\xbb\xcc"*64)*64))+chunk(b"IEND",b"")
class KitTests(unittest.TestCase):
    def test_immersive_tutorial_requires_matched_system_window(self):
        title={"text":"Viewing full screen","package":"com.android.systemui"}
        ok={"text":"Got it","package":title["package"],"clickable":"true","enabled":"true","bounds":"[1589,413][1765,533]"}
        self.assertEqual(immersive_tip([title,ok]),[1589,413,1765,533])
        self.assertIsNone(immersive_tip([ok]))
        self.assertIsNone(immersive_tip([title,ok,ok]))
        self.assertIsNone(immersive_tip([title,dict(ok,package="app.airhand.android.debug")]))
        self.assertIsNone(immersive_tip([title,dict(ok,enabled="false")]))
        self.assertIsNone(immersive_tip([title,dict(ok,text="Allow")]))
    def test_png_dimensions(self):
        self.assertEqual((png_info(sample_png())["width"],png_info(sample_png())["height"]),(64,64))
    def test_corrupt_png(self):
        b=bytearray(sample_png());b[45]^=1
        with self.assertRaises(ValueError):png_info(b)
    def test_truncated_png(self):
        with self.assertRaises(ValueError):png_info(sample_png()[:-4])
    def test_invalid_name(self):
        with self.assertRaises(ValueError):safe_name("../private")
    def test_manifest_and_tampering(self):
        with tempfile.TemporaryDirectory() as tmp:
            d=Path(tmp);r=start("unit-test-fixture",d,"synthetic")
            capture(d,r,"integrity",sample_png(),[{"test":"synthetic integrity only"}]);finish(d,r,True)
            script=str(Path(__file__).parent/"verify_evidence.py")
            ok=subprocess.run([sys.executable,script,str(d)],capture_output=True)
            self.assertEqual(ok.returncode,0)
            (d/"integrity.png").write_bytes(sample_png()[:-4])
            bad=subprocess.run([sys.executable,script,str(d)],capture_output=True)
            self.assertNotEqual(bad.returncode,0)
    def test_empty_output_required(self):
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp)/"old.txt").write_text("stale")
            with self.assertRaises(ValueError): start("synthetic",tmp,"test")
    def test_selector_unique_and_bounds(self):
        node={"text":"Actual marker","bounds":"[12,20][90,50]"}
        self.assertEqual(rect(locate([node],{"text":"Actual marker"})),[12,20,90,50])
        with self.assertRaises(LookupError):locate([node,node],{"text":"Actual marker"})
        with self.assertRaises(LookupError):locate([node],{"text":"Missing"})
    def test_invalid_bounds(self):
        with self.assertRaises(ValueError):rect({"bounds":"[1,1][1,1]"})
    def test_command_status(self):
        with tempfile.TemporaryDirectory() as tmp:
            script=str(Path(__file__).parent/"run_checked.py")
            for rc in (0,7):
                out=Path(tmp)/f"{rc}.json"
                p=subprocess.run([sys.executable,script,"--out",str(out),"--",sys.executable,"-c",f"raise SystemExit({rc})"])
                self.assertEqual(p.returncode,rc); self.assertEqual(json.loads(out.read_text())["exit_code"],rc)
if __name__=="__main__":unittest.main(verbosity=2)
