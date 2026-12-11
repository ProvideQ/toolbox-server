import argparse
import csv
import os
import sys
import time
from math import sqrt

import numpy as np
from gurobipy import QuadExpr, read
from qrisp.core import demux
from qrisp.qaoa import (
    QAOAProblem,
    RX_mixer,
    create_QUBO_cl_cost_function,
    create_QUBO_cost_operator,
    def_backend,
)
from qrisp_qubo_util.permutation import create_perm_specifiers, eval_perm_old

from qrisp import QuantumArray, QuantumFloat, QuantumVariable, cyclic_shift, h, x

parser = argparse.ArgumentParser(
    prog="DWave QUBO solver",
    description="A CLI Program to initiate solving LP files with Qrisps QAOA Solver",
    epilog="Made by Lucas Berger for scientific purposes",
)

parser.add_argument("file")
parser.add_argument("--output-file")
parser.add_argument("--size-gate")
parser.add_argument(
    "--trace-file",
    help="Optional CSV that receives one row per objective evaluation "
    "(step,elapsed_sec,best_in_batch_energy,expected_energy)",
)

args = parser.parse_args()

m = read(args.file)

vars = [x.VarName for x in m.getVars() if x.VType == "B"]

qubo_size = len(vars)
size = int(sqrt(qubo_size))
qubo = np.zeros((qubo_size, qubo_size))
# gurobipy returns a LinExpr, which has no quadratic part, if all terms are linear
obj = QuadExpr(m.getObjective())
linear = obj.getLinExpr()


def refuse(reason):
    """Exits with EX_DATAERR, which the server reports as an invalid input."""
    print(reason, file=sys.stderr)
    sys.exit(os.EX_DATAERR)


if size * size != qubo_size:
    refuse(f"{qubo_size} variables is not a square; this solver needs a k-city permutation QUBO (n = k²)")
if args.size_gate and int(args.size_gate) < size:
    refuse(f"Stop execution to prevent denial of service due to a large QUBO. Size of the QUBO as VRP ({size})")
if any(linear.getCoeff(k) != 0 and linear.getVar(k).VType == "B" for k in range(linear.size())):
    refuse("Linear terms outside the quadratic bracket are not supported")

for term in range(obj.size()):
    num = obj.getCoeff(term)
    i = vars.index(obj.getVar1(term).VarName)
    j = vars.index(obj.getVar2(term).VarName)

    qubo[i, j] = num

cl_cost_function = create_QUBO_cl_cost_function(qubo)

if args.trace_file:
    # QAOAProblem calls the classical cost function exactly once per optimizer evaluation,
    # so wrapping it records the anytime trace without changing what the solver does.
    trace_handle = open(args.trace_file, "w", newline="")
    trace_writer = csv.writer(trace_handle)
    trace_writer.writerow(["step", "elapsed_sec", "best_in_batch_energy", "expected_energy"])
    trace_start = time.perf_counter()
    trace_step = 0
    untraced_cl_cost_function = cl_cost_function

    def cl_cost_function(counts):
        global trace_step
        expected_energy = untraced_cl_cost_function(counts)
        best_in_batch_energy = min(untraced_cl_cost_function({meas: 1}) for meas in counts)
        trace_step += 1
        trace_writer.writerow(
            [trace_step, time.perf_counter() - trace_start, best_in_batch_energy, expected_energy]
        )
        trace_handle.flush()
        return expected_energy

problem = QAOAProblem(
    create_QUBO_cost_operator(qubo),
    RX_mixer,
    cl_cost_function,
)


def init_func(qarg: QuantumArray):
    perm_specifiers = create_perm_specifiers(size)
    for qv in perm_specifiers:
        h(qv)
    perm = QuantumArray(QuantumFloat(int(np.ceil(np.log2(size)))), size)
    eval_perm_old(perm_specifiers, city_amount=size, qa=perm)

    for i in range(size * size):
        x_pos = int(i % size)
        if x_pos == 0:
            x(qarg[i])

    for i in range(size):
        cyclic_shift(qarg[i * size : (i + 1) * size], shift_amount=perm[i])

    for i in reversed(range(len(perm_specifiers))):
        demux(perm[i], perm_specifiers[i], perm[i:], permit_mismatching_size=True)

    for i in range(len(perm)):
        perm[i] -= i

    perm.delete()


problem.set_init_function(init_func)


qarg = QuantumArray(qtype=QuantumVariable(1), shape=(qubo_size))
res = problem.run(qarg, mes_kwargs={"backend": def_backend}, depth=1)
res = dict(list(res.items())[:1])

if args.trace_file:
    trace_handle.close()

if args.output_file:
    # write the solution in the standardized lp-solution format:
    # one "<variable> <value>" assignment per line, in the variable order of the LP file
    with open(args.output_file, "w") as out:
        for var_name, bit in zip(vars, list(list(res.keys())[0])):
            out.write(f"{var_name} {bit}\n")
else:
    print(list(list(res.keys())[0]))
