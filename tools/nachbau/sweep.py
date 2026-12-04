"""Jeden Startwert einzeln verändern und die Treffer über alle Fälle zählen.  Aufruf: python3 sweep.py"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sim import DEF, run_new, MARTIN, OWN, NEW
ALL = MARTIN + OWN + NEW
BASE = dict(DEF)
def bad(P): return [t['typed'] + ('+b' if t.get('bewusst') else '') + '→' + run_new(t, P)[0] for t in ALL if run_new(t, P)[0].lower() not in {x.lower() for x in t['want']}]
b = bad(BASE); print('Basis', len(ALL) - len(b), b)
for k, vals in dict(alpha=[1000, 3000, 30000, 100000], U=[1e-8, 1e-9, 1e-11, 1e-12], X=[1, 1.5, 3, 5, 10], B=[5, 10, 200], F=[1, 2, 5, 10],
                    g=[0.3, 0.5, 0.9, 1.0], sigma=[0.2, 0.25, 0.35, 0.4, 0.5], sub_near=[0.0005, 0.005], sub_far=[2e-5, 2e-3],
                    swap=[0.0005, 0.001, 0.004, 0.01], space=[0.0005, 0.01], lam=[0.7, 0.85, 1.15, 1.3]).items():
    for v in vals:
        P = dict(BASE); P[k] = v; b = bad(P)
        print(f'{k}={v}: {len(ALL) - len(b)}  {b}')
P = dict(BASE); b = [t['typed'] for t in ALL if run_new(t, P, mode='mitte')[0].lower() not in {x.lower() for x in t['want']}]; print('Finger immer Tastenmitte', len(ALL) - len(b), b)
