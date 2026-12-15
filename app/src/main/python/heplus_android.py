"""Android bridge for He+ Studio. The language engine remains a separate module."""
import contextlib
import io
import os
import builtins
from pathlib import Path

from hep_v10 import Interpreter


def run_source(source: str, working_directory: str, input_text: str = "") -> str:
    """Run one He+ source buffer and return stdout/stderr as text."""
    output = io.StringIO()
    error = io.StringIO()
    old_cwd = os.getcwd()
    old_input = builtins.input
    input_lines = iter(input_text.splitlines())
    def app_input(prompt=""):
        if prompt:
            print(prompt, end="")
        try:
            return next(input_lines)
        except StopIteration:
            raise EOFError("No more input values were supplied in He+ Studio.")
    try:
        builtins.input = app_input
        Path(working_directory).mkdir(parents=True, exist_ok=True)
        os.chdir(working_directory)
        interpreter = Interpreter(base_dir=working_directory)
        with contextlib.redirect_stdout(output), contextlib.redirect_stderr(error):
            program = interpreter.compile(source, "<He+ Studio>")
            interpreter.execute(program)
    except Exception as exc:
        error.write(f"He+ error: {exc}\n")
    finally:
        builtins.input = old_input
        os.chdir(old_cwd)
    return output.getvalue() + error.getvalue()


def check_source(source: str) -> str:
    """Compile without executing; return a concise result."""
    try:
        program = Interpreter().compile(source, "<He+ Studio>")
        return f"Syntax OK — {program.token_count} tokens."
    except Exception as exc:
        return f"He+ error: {exc}"
