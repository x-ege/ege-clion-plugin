import importlib.util
import subprocess
import unittest
from pathlib import Path
p=Path(__file__).with_name("clion-linux-gui.py")
spec=importlib.util.spec_from_file_location("qa_gui",p)
gui=importlib.util.module_from_spec(spec)
spec.loader.exec_module(gui)

HEADER="level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext\n"
class TestHarness(unittest.TestCase):
    def test_missing_and_malformed_fields(self):
        valid="5\t1\t3\t1\t1\t1\t20\t40\t30\t12\t99.01\tNew\n"
        right="5\t1\t3\t1\t1\t2\t55\t40\t50\t12\t79.1\tProject\n"
        for bad in ("Warning line\n", "5\t1\t3\t1\t1\t1\t20\t40\t30\t12\t90.0\n",
                    "5\t1\t3\t1\t1\t1\tbad\t40\t30\t12\t90.0\tOther\n",
                    "5\t1\t3\t1\t1\t1\t20\t40\t30\t12\tbad\tOther\n",
                    "1\t1\t3\t1\t1\t1\t20\t40\t30\t12\t-1\t\n"):
            rows=gui.parse_ocr(HEADER+bad+valid+right)
            self.assertEqual(len(rows),2)
            self.assertEqual(gui.phrase(rows,"New Project"),(62,46))
        self.assertEqual(gui.parse_ocr(HEADER),[])
        self.assertIsNone(gui.phrase(gui.parse_ocr(HEADER+valid+right+valid+right),"New Project"))
    def test_window_manager_waiting(self):
        def initial(*args):
            if args[0]=="wmctrl":raise subprocess.CalledProcessError(1,args)
            return "xwininfo: Window id: root"
        self.assertEqual(gui.window_listing(initial),"xwininfo: Window id: root")
        self.assertEqual(gui.window_listing(lambda *a:""),"")
        self.assertEqual(gui.window_listing(lambda *a:"0x1001 CLion User Agreement"),"0x1001 CLion User Agreement")
    def test_exact_agreement_only(self):
        t=("JETBRAINS USER AGREEMENT Version 2.0, effective as of April 10, 2025 "
           "I confirm that I have read and accept the terms of this User Agreement Continue")
        self.assertTrue(gui.exact_agreement(t,"CLion User Agreement"))
        self.assertFalse(gui.exact_agreement(t.replace("2.0","2.1"),"CLion User Agreement"))
        self.assertFalse(gui.exact_agreement(t,"Activate License"))
        self.assertFalse(gui.exact_agreement(t.replace("I confirm",""),"CLion User Agreement"))

if __name__=="__main__": unittest.main()
