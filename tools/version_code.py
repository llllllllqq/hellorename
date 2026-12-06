#!/usr/bin/env python3
"""派生单调递增的 Android versionCode（外部评审 M-9）。

背景：以前 versionCode 直接用 `GITHUB_RUN_NUMBER` 加固定 floor。workflow 改名/拆分会让
run number 从 1 重新计数，重跑旧 tag 也可能算出比已发布版本更小的 code，导致
「新版本不能覆盖安装」或「旧 tag 的资产被更低的 code 覆盖」。

规则：`versionCode = max(run_number, floor, previous_release_versionCode + 1)`。
- `--previous` 从最新 Release 正文的 `versionCode: N` 行解析（workflow 负责取），缺省 0；
- `--floor` 是历史发布下限，防 run number 重置；
- 三者取最大，保证严格大于上一次发布（previous 存在时）。

用法：
    python3 tools/version_code.py --run 31 --floor 29 --previous 29   # -> 31
    python3 tools/version_code.py --self-test

纯标准库；只做数值计算，不访问网络/文件。
"""

from __future__ import annotations

import argparse
import sys


def next_version_code(run: int, floor: int, previous: int) -> int:
    """返回 max(run, floor, previous+1)：既防 run number 重置，也保证比上一次发布大。"""
    if run < 0 or floor < 0 or previous < 0:
        raise ValueError("run / floor / previous 不能为负数")
    return max(run, floor, previous + 1)


def self_test() -> int:
    """本地可验证的断言：不依赖 CI 也能证明单调性规则没写反。"""
    cases = [
        # (run, floor, previous) -> 期望
        ((30, 29, 0), 30),  # 正常递增
        ((1, 29, 0), 29),  # workflow 改名后 run 归 1：floor 兜底
        ((1, 29, 29), 30),  # 重跑旧 tag：必须比已发布 29 大
        ((31, 29, 29), 31),  # run 已经更大
        ((0, 0, 0), 1),  # 首次发布
        ((5, 300, 10), 300),  # floor 最大
        ((100, 29, 99), 100),  # previous+1 不是最大
        ((40, 29, 100), 101),  # previous+1 最大
    ]
    failures: list[str] = []
    for (run, floor, previous), expected in cases:
        actual = next_version_code(run, floor, previous)
        if actual != expected:
            failures.append(
                f"next_version_code({run}, {floor}, {previous}) = {actual}，期望 {expected}"
            )
    for bad in (-1, -5):
        try:
            next_version_code(bad, 0, 0)
        except ValueError:
            pass
        else:
            failures.append(f"负数 run={bad} 应当抛 ValueError")
    if failures:
        print("SELF-TEST FAIL:")
        for failure in failures:
            print(f"  - {failure}")
        return 1
    print(f"SELF-TEST PASS: {len(cases) + 2} 条 versionCode 单调性断言通过")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--run", type=int, help="当前 workflow 的 GITHUB_RUN_NUMBER")
    parser.add_argument("--floor", type=int, default=0, help="历史发布下限")
    parser.add_argument("--previous", type=int, default=0, help="上一次发布的 versionCode")
    parser.add_argument("--self-test", action="store_true", help="只跑内置断言")
    args = parser.parse_args()

    if args.self_test:
        return self_test()

    if args.run is None:
        parser.error("需要 --run（或 --self-test）")
    try:
        code = next_version_code(args.run, args.floor, args.previous)
    except ValueError as exc:
        print(f"参数错误: {exc}", file=sys.stderr)
        return 2
    print(code)
    return 0


if __name__ == "__main__":
    sys.exit(main())
