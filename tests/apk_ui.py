"""Compatibility entry point. Share one isolated fixture and UI suite with HarmonyOS."""
from pathlib import Path
import runpy

ROOT = Path(__file__).resolve().parents[2] / 'AgencyOS-Mobile'
OUT = ROOT / '.runtime/qa'
ORIGIN = 'http://127.0.0.1:5378'

if __name__ == '__main__':
    runpy.run_path(str(ROOT / 'tests/apk_ui.py'), run_name='__main__')
