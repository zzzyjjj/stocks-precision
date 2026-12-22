import sys
from pathlib import Path

# 允许从仓库根目录执行 pytest ai/tagging/tests
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
