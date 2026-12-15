# He+ v1.0.0

**He+** is a small general-purpose programming language with its own syntax, lexer, parser, AST, runtime, built-in modules, and command-line tools. The implementation currently uses Python as its host runtime. The same interpreter and `.hep` source files are used on Windows and Android; there is no separate mobile syntax.

> Release status: **v1.0.0**. The language core and local project CLI are included. Automated tests pass in the development environment; real-device testing on Windows and Android/Pydroid is still required before claiming verified support on those exact devices.

## Requirements

- Python 3.11 or newer. The package uses only the Python standard library.
- No third-party Python packages are required.

## Quick start — Windows

1. Extract the ZIP into a normal folder.
2. Open that folder in File Explorer.
3. Open Command Prompt in the folder (click the address bar, type `cmd`, press Enter).
4. Run:

   ```bat
   py run_heplus.py
   ```

   This runs `hello.hep`. It is intentionally empty, so it produces no output until you add code.

5. Open `hello.hep` in a text editor, add He+ code, save, and run the launcher again.

To run a different file:

```bat
py run_heplus.py examples\functions.hep
```

To use the interpreter directly:

```bat
py hep_v10.py run examples\functions.hep
py hep_v10.py check examples\functions.hep
py hep_v10.py version
py hep_v10.py help
py hep_v10.py new MyProject
cd MyProject
py ..\hep_v10.py run
```

## Quick start — Android / Pydroid 3

1. Extract the ZIP into a folder that Pydroid 3 can access.
2. In Pydroid 3, open `run_heplus.py` from that extracted folder.
3. Keep `run_heplus.py`, `hep_v10.py`, and `hello.hep` together in the same folder.
4. Press **Run** in Pydroid 3.
5. Edit and save a `.hep` file, then run `run_heplus.py` again. The launcher shows a file menu: press Enter for `hello.hep`, choose a number for another file, or type a path.

To verify the interpreter on Android, open `run_smoke_test.py` in Pydroid 3 and press Run. Expected output is the smoke-test heading, `84`, and `9.0`.

To run another `.hep` file on mobile, choose it from the launcher’s numbered menu. You no longer need to edit the launcher. This is a Pydroid-based runner workflow, not yet a standalone Android app or a system-wide `.hep` file association.

## Language syntax reference

### Variables and values

```heplus
:: fixedValue = 10!       # immutable binding
:= score = 0!             # mutable binding
score += 5!

:: nothing = nil!
:: enabled = true!
:: items = [1, 2, 3]!
:: settings = {"volume": 80}!
:: pair = ("left", "right")!
```

`::` declares an immutable binding. `:=` declares a mutable binding. `!` terminates a statement.

### Output and input

```heplus
show("Hello, He+!")!
showInline("Enter your name: ")!
:: name = askin()!
```

### Operators

- Arithmetic: `+`, `-`, `*`, `/`, `//`, `%`, `**`
- Comparison: `==`, `!=`, `~=`, `<`, `<=`, `>`, `>=`
- Logical: `&&`, `\\|`, `~` (also `and`, `or`, `not`)
- String concatenation: `++`
- Compound assignment: `+=`, `-=`, `*=`, `/=`, `%=`
- Pipeline: `|>`
- Membership: `in`

`~=` is approximate numeric equality (relative tolerance 0.1%, with a small absolute tolerance).

### Conditions and loops

```heplus
? score >= 50 {
    show("Passed")!
} : {
    show("Try again")!
}

loop score < 10 {
    score += 1!
}

foreach item -> ["red", "green", "blue"] {
    show(item)!
}
```

### Functions, defaults, recursion, and lambdas

```heplus
fn greet(name = "world") {
    show("Hello " ++ name ++ "!")!
}

greet()!
greet("He+")!

fn factorial(n) {
    ? n <= 1 { send 1! }
    : { send n * factorial(n - 1)! }
}

:: add = lam(a, b = 2) <-> a + b!
show(add(5))!
```

Functions support recursion, closures, positional arguments, and default parameters. Required parameters cannot follow optional parameters.

### Collections

Lists, maps, and tuples support construction, indexing, and iteration. Lists and maps support indexed assignment:

```heplus
:= values = [10, 20, 30]!
values[1] = 99!
values[2] += 5!
show(values[1])!
```

### Classes and object-oriented programming

```heplus
classify Animal {
    := name = "unnamed"!

    fn init(name) {
        this.name = name!
    }

    fn speak() {
        send this.name ++ " makes a sound"!
    }
}

classify Dog extends Animal {
    fn speak() {
        send super.speak() ++ "!"!
    }
}
```

Supported OOP features:

- Constructors through `init()`
- Inheritance and method overriding
- Parent method / constructor calls through `super`
- `static` fields and methods
- `public`, `private`, and `protected` member access
- `contract` declarations and `implements` validation
- `abstract classify` and `abstract fn`
- Instance getters and setters using `get name()` and `set name(value)`

Example member declarations:

```heplus
classify Counter {
    private := value = 0!
    static :: category = "counter"!

    get current() { send this.value! }
    set current(next) { this.value = next! }
}
```

Static getters and setters are not supported in v1.0.0.

### Error handling

```heplus
try {
    throw "Something went wrong"!
} catch problem {
    show(problem)!
} finally {
    show("Finished")!
}
```

Runtime errors include line, column, and statement-kind diagnostics where available.

### Modules

Built-in modules:

- `math`: `sqrt`, `pow`, `pi`, `e`, `sin`, `cos`, `tan`, `floor`, `ceil`, `fabs`, `factorial`, `log`, `log10`, `degrees`, `radians`
- `random`: `randint`, `random`, `choice`, `shuffle`, `uniform`
- `time`: `now`, `sleep`, `clock`
- `text`: `upper`, `lower`, `length`, `replace`, `split`, `join`, `trim`
- `json`: `parse`, `stringify`
- `statistics`: `mean`, `median`, `mode`, `stdev`
- `file`: `read`, `write`, `exists`
- `system`: `platform`, `version`, `python`
- `convert`: `int`, `float`, `text`, `bool`
- `path`: `join`, `exists`, `name`, `parent`
- `collections`: `counter`, `deque`
- `regex`: `search`, `findall`, `replace`

Import syntax:

```heplus
bring math!
bring sqrt, pi <- math!
bring "math_tools.hep"!
```

Custom modules are cached by resolved file path. Circular imports are detected and reported.

## Command-line interface (CLI)

Run these commands from Command Prompt in the folder containing `hep_v10.py`:

```bat
py hep_v10.py new MyProject
cd MyProject
py ..\hep_v10.py run
py ..\hep_v10.py check main.hep
```

Commands:

- `new <name>`: create `hep.project`, `main.hep`, `modules/`, and `packages/`.
- `run [file.hep]`: run a file. With no file, run the `entry` in `hep.project`; outside a project, use `hello.hep`.
- `check <file.hep>`: tokenize and parse without executing.
- `version` / `help`: display version and command help.
- No command: start interactive mode. Enter a multi-line submission, then submit it with a blank line. Type `:quit` to exit. Variables persist between submissions.

`hep.py` is a Python entry point and `hep.bat` is a Windows shortcut. These do not automatically install a globally available `hep` command or modify PATH. On Android, continue using Pydroid 3 and `run_heplus.py`; the same interpreter and `.hep` files are used. The `new`, `run`, and `check` commands are available by running `hep_v10.py` with arguments in a terminal-capable environment.

Python API: `Interpreter.compile(source)` returns a `CompiledProgram`; `Interpreter.execute(program)` runs it.

## Project layout

```text
HePlus_v1.0_Dev/
├── hep_v10.py
├── hep.py
├── hep.bat
├── run_heplus.py
├── run_smoke_test.py
├── hello.hep
├── hep.project (created by `hep new` inside projects)
├── README.md
├── CHANGELOG.md
├── VERSION.txt
├── WINDOWS_SETUP.txt
├── ANDROID_SETUP.txt
├── HEP_COMMANDS.txt
├── examples/
│   ├── functions.hep
│   ├── oop.hep
│   ├── modules.hep
│   └── math_tools.hep
└── tests/
    ├── test_heplus.py
    ├── smoke.hep
    └── compat/
        └── v09_smoke.hep
```

## Important boundaries

- v1.0.0 is a stable version label for this package, not a claim that the language is bug-free.
- The interpreter is Python-powered; He+ source is not compiled to native machine code.
- Graphics and game-development APIs are not part of v1.0 core; they are planned for a later He+ release.
- Interactive breakpoints/stepping, formatter, linter, and remote package registry are not included in v1.0.0.
- Platform testing on target Windows and Android devices must still be completed.
