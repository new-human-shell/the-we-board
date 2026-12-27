"""Run the production model on one of the frozen omitted-letter workloads."""
import sys
from build import EXPECTED, SPACE

sys.path.insert(0, str(SPACE))
from evaluate import main

if __name__ == '__main__':
    main(EXPECTED.values())
