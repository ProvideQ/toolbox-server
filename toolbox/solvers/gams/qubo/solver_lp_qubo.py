import gamspy as gp
import gurobipy
import json
import os
import sys

# Import parse_qubo_from_lp from sibling _utility directory
# Add the parent (solvers) directory to enable the import
script_dir = os.path.dirname(os.path.abspath(__file__))
solvers_dir = os.path.join(script_dir, '..', '..')
sys.path.insert(0, solvers_dir)

from _utility.parse_qubo_from_lp import parse_qubo_from_lp

arg_count = len(sys.argv) - 1
if arg_count != 2:
    raise TypeError(f'This script expects exactly 2 arguments but got {arg_count}. Input file (argument 1) and output file (argument 2).')

input_path = sys.argv[1]
output_path = sys.argv[2]

lp_model = gurobipy.read(input_path)
variable_names, quadratic_terms, linear_terms, constant = parse_qubo_from_lp(lp_model)

container = gp.Container()

# The QUBO matrix is indexed by variable names: "row" and "column" both run over all variables
row = gp.Set(container, name="row", records=variable_names)
column = gp.Alias(container, name="column", alias_with=row)
quadratic_coefficient = gp.Parameter(
    container, name="quadratic_coefficient", domain=[row, column],
    records=[
        (variable_names[first], variable_names[second], coefficient)
        for (first, second), coefficient in quadratic_terms.items()
    ] or None,
)
linear_coefficient = gp.Parameter(
    container, name="linear_coefficient", domain=[row],
    records=[(variable_names[index], coefficient) for index, coefficient in linear_terms.items()] or None,
)

# One 0/1 decision per QUBO variable
decision = gp.Variable(container, name="decision", domain=[row], type="binary")

# The energy: the coefficients of all variables that are 1, and of all pairs that are both 1
linear_energy = gp.Sum(row, linear_coefficient[row] * decision[row])
quadratic_energy = gp.Sum((row, column), quadratic_coefficient[row, column] * decision[row] * decision[column])
qubo_model = gp.Model(
    container, name="qubo", problem="MIQCP",
    sense="min" if lp_model.ModelSense == gurobipy.GRB.MINIMIZE else "max",
    # gurobipy has already applied the "/ 2" of the LP format to the quadratic terms
    objective=quadratic_energy + linear_energy + constant,
)

print("Solving model natively...")
qubo_model.solve(solver="SCIP", solver_options={"lp/solver": '"highs"'},
                 output=sys.stdout, options=gp.Options(time_limit=60))

print(f"\n--- Solver Status: {qubo_model.status} ---")
print(f"--- Objective Value: {qubo_model.objective_value} ---")

# The output lists the variables that are 1; without a solution there are no records
solution = {}
if decision.records is not None:
    for name, value in zip(decision.records["row"], decision.records["level"]):
        if value > 0.5:
            solution[name] = 1.0

with open(output_path, "w") as f:
    json.dump(solution, f, indent=4)

print(f"--- Extracted {len(solution)} active variables to {output_path} ---")
