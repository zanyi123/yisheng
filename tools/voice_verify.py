# -*- coding: utf-8 -*-
"""声纹校验：比较两段音频的说话人相似度（Resemblyzer d-vector 余弦相似度）
用法：voice_verify.py <参考wav> <对比wav> [对比2] ...
同一说话人一般 > 0.7~0.8；不同人/混入他人 < 0.5。
"""
import sys
import numpy as np
from resemblyzer import VoiceEncoder, preprocess_wav

def embed(path, encoder):
    f = preprocess_wav(path)
    return encoder.embed_utterance(f)

if __name__ == "__main__":
    ref = sys.argv[1]
    cands = sys.argv[2:]
    enc = VoiceEncoder()
    ref_e = embed(ref, enc)
    print(f"参考: {ref}")
    for c in cands:
        e = embed(c, enc)
        sim = float(np.dot(ref_e, e) / (np.linalg.norm(ref_e) * np.linalg.norm(e)))
        judge = "同一个人 ✓" if sim >= 0.70 else ("可疑（0.6-0.7）" if sim >= 0.60 else "不是同一人 ✗")
        print(f"  {c}\n    相似度 {sim:.3f}  {judge}")
