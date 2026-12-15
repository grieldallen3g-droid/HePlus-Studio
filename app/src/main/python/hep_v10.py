# He+ v1.0.0 — unified interpreter for Windows and Android
# Python 3.11+
# One syntax, not separate normal/mobile editions.
# Keep original keyboard-accessible symbols: ::, :=, ?, :, !, +, etc.
# Use keyboard-friendly spellings only where the original glyph is awkward:
# blocks {}, lists [], maps {}, functions fn, loop/foreach, lam,
# show/askin, ++ (concatenation), |> (pipeline), and -> (foreach).
# Original Unicode spellings remain accepted for backward compatibility.
# The only statement terminator is ! (semicolon is NOT supported).

from dataclasses import dataclass
import sys
import math
import operator
import random as _random
import time as _time
import json as _json
import statistics as _statistics
import platform as _platform
import collections as _collections
import re as _re
from pathlib import Path

# ---------- Errors and tokens ----------

class HepError(Exception):
    pass

@dataclass
class Token:
    kind: str
    value: object
    line: int
    column: int

# Unicode spellings remain supported. ASCII spellings are the mobile-friendly
# equivalents. Square brackets serve as both list delimiters (prefix position)
# and indexing delimiters (after an expression), as in Python.
OPERATORS = {
    "::": "CONST", ":=": "VAR", "⇐": "ASSIGN", "<-": "ASSIGN",
    "+=": "PLUS_ASSIGN", "-=": "MINUS_ASSIGN", "*=": "STAR_ASSIGN",
    "/=": "SLASH_ASSIGN", "%=": "MOD_ASSIGN", "~=": "APPROX",
    "⟦": "LBRACE", "⟧": "RBRACE", "{": "LBRACE", "}": "RBRACE",
    "⟨": "LBRACKET", "⟩": "RBRACKET", "[": "LBRACKET", "]": "RBRACKET",
    "⟪": "LMAP", "⟫": "RMAP", "«": "LTUPLE", "»": "RTUPLE",
    "ƒ": "FN", "λ": "LAMBDA", "⟳": "WHILE", "⟲": "FOREACH",
    "|>": "PIPE", "⁂": "PIPE",  # ⁂ remains a legacy pipeline alias
    "⊕": "CONCAT", "++": "CONCAT", "⊗": "CARTESIAN", "≔": "MATCH", "∈": "IN",
    "<->": "LAMBDA_ARROW", "⟶": "LAMBDA_ARROW", "->": "FOREACH_ARROW",
    "\\|": "OR", "&&": "AND", "||": "OR", "==": "EQ", "!=": "NE",
    "<=": "LE", ">=": "GE", "//": "FLOORDIV", "<<": "LSHIFT",
    ">>": "RSHIFT", "?": "QUESTION", "+": "PLUS", "-": "MINUS",
    "**": "POWER", "*": "STAR", "/": "SLASH", "%": "MOD", "<": "LT", ">": "GT",
    "=": "EQUAL", "!": "BANG", ":": "COLON", ",": "COMMA",
    ".": "DOT", "(": "LPAREN", ")": "RPAREN", "&": "BITAND",
    "|": "BITOR", "^": "BITXOR", "~": "NOT",
}

KEYWORDS = {
    "true": ("BOOL", True), "false": ("BOOL", False),
    "nil": ("NULL", None), "null": ("NULL", None),  # null retained as a compatibility alias
    "stop": ("BREAK", "stop"), "break": ("BREAK", "break"),
    "skip": ("CONTINUE", "skip"), "continue": ("CONTINUE", "continue"),
    "lam": ("LAMBDA", "lam"), "lambda": ("LAMBDA", "lambda"),
    "loop": ("WHILE", "loop"), "while": ("WHILE", "while"),
    "foreach": ("FOREACH", "foreach"),
    "send": ("RETURN", "send"), "return": ("RETURN", "return"),
    "and": ("AND", "and"), "or": ("OR", "or"), "not": ("NOT", "not"),
    "in": ("IN", "in"), "fn": ("FN", "fn"),
    "cartesian": ("CARTESIAN", "cartesian"),
    "match": ("MATCH", "match"),
    "classify": ("CLASSIFY", "classify"),
    "extends": ("EXTENDS", "extends"),
    "public": ("PUBLIC", "public"),
    "private": ("PRIVATE", "private"),
    "protected": ("PROTECTED", "protected"),
    "static": ("STATIC", "static"),
    "abstract": ("ABSTRACT", "abstract"),
    "contract": ("CONTRACT", "contract"),
    "implements": ("IMPLEMENTS", "implements"),
    "bring": ("BRING", "bring"),
    "try": ("TRY", "try"), "catch": ("CATCH", "catch"),
    "finally": ("FINALLY", "finally"), "throw": ("THROW", "throw"),
}

class Lexer:
    def __init__(self, source):
        self.source = source
        self.i = 0
        self.line = 1
        self.col = 1
        self.tokens = []

    def peek(self, n=0):
        p = self.i + n
        return self.source[p] if p < len(self.source) else "\0"

    def advance(self):
        c = self.peek()
        if c == "\0":
            return c
        self.i += 1
        if c == "\n":
            self.line += 1
            self.col = 1
        else:
            self.col += 1
        return c

    def emit(self, kind, value, line, col):
        self.tokens.append(Token(kind, value, line, col))

    def scan(self):
        while self.peek() != "\0":
            c = self.peek()
            if c.isspace():
                self.advance()
                continue
            if c == "#":
                while self.peek() not in ("\n", "\0"):
                    self.advance()
                continue
            if c == "/" and self.peek(1) == "*":
                line, col = self.line, self.col
                self.advance(); self.advance()
                while not (self.peek() == "*" and self.peek(1) == "/"):
                    if self.peek() == "\0":
                        raise HepError(f"Unterminated comment at {line}:{col}")
                    self.advance()
                self.advance(); self.advance()
                continue
            line, col = self.line, self.col
            if c in ('"', "'"):
                quote = self.advance()
                chars = []
                escapes = {"n": "\n", "t": "\t", "r": "\r",
                           "\\": "\\", '"': '"', "'": "'"}
                while self.peek() not in (quote, "\0"):
                    ch = self.advance()
                    if ch == "\n":
                        raise HepError(f"Unterminated string at {line}:{col}")
                    if ch == "\\":
                        e = self.advance()
                        if e not in escapes:
                            raise HepError(f"Invalid escape at {self.line}:{self.col}")
                        chars.append(escapes[e])
                    else:
                        chars.append(ch)
                if self.peek() != quote:
                    raise HepError(f"Unterminated string at {line}:{col}")
                self.advance()
                self.emit("STRING", "".join(chars), line, col)
                continue
            if c.isdigit():
                start = self.i
                while self.peek().isdigit():
                    self.advance()
                kind = "INT"
                if self.peek() == "." and self.peek(1).isdigit():
                    kind = "FLOAT"
                    self.advance()
                    while self.peek().isdigit():
                        self.advance()
                raw = self.source[start:self.i]
                self.emit(kind, float(raw) if kind == "FLOAT" else int(raw), line, col)
                continue
            # Check symbolic operators before identifier scanning. Several
            # Unicode operators (ƒ, λ, etc.) are classified as alphabetic by Python.
            matched = False
            for size in sorted({len(op) for op in OPERATORS}, reverse=True):
                op = self.source[self.i:self.i + size]
                if op in OPERATORS:
                    for _ in range(size):
                        self.advance()
                    self.emit(OPERATORS[op], op, line, col)
                    matched = True
                    break
            if matched:
                continue
            if c.isalpha() or c == "_":
                start = self.i
                while self.peek().isalnum() or self.peek() == "_":
                    self.advance()
                word = self.source[start:self.i]
                if word in KEYWORDS:
                    k, v = KEYWORDS[word]
                    self.emit(k, v, line, col)
                else:
                    self.emit("IDENT", word, line, col)
                continue
            matched = False
            for size in (2, 1):
                op = self.source[self.i:self.i + size]
                if op in OPERATORS:
                    for _ in range(size):
                        self.advance()
                    self.emit(OPERATORS[op], op, line, col)
                    matched = True
                    break
            if matched:
                continue
            raise HepError(f"Unexpected character {c!r} at {line}:{col}")
        self.emit("EOF", None, self.line, self.col)
        return self.tokens

# ---------- Parser / AST ----------

@dataclass
class Node:
    kind: str
    data: tuple
    line: int = 1
    column: int = 1

@dataclass(frozen=True)
class CompiledProgram:
    """A parsed He+ program, ready for execution by an Interpreter."""
    tree: Node
    source_name: str = "<memory>"
    token_count: int = 0

class Parser:
    PRECEDENCE = {
        "PIPE": 1, "OR": 2, "AND": 3,
        "EQ": 4, "NE": 4, "APPROX": 4, "LT": 4, "LE": 4, "GT": 4, "GE": 4, "IN": 4,
        "BITOR": 5, "BITXOR": 6, "BITAND": 7,
        "PLUS": 8, "MINUS": 8, "CONCAT": 8,
        "STAR": 9, "SLASH": 9, "FLOORDIV": 9, "MOD": 9, "CARTESIAN": 9,
        "POWER": 10,
    }

    def __init__(self, tokens):
        self.t = tokens
        self.i = 0

    def peek(self):
        return self.t[self.i]

    def check(self, *kinds):
        return self.peek().kind in kinds

    def take(self, kind=None):
        tok = self.peek()
        if kind and tok.kind != kind:
            raise HepError(f"Expected {kind}, got {tok.kind} at {tok.line}:{tok.column}")
        self.i += 1
        return tok

    def match(self, *kinds):
        if self.check(*kinds):
            return self.take()
        return None

    def program(self):
        items = []
        while not self.check("EOF"):
            items.append(self.statement())
        return Node("block", (items,))

    def block(self):
        self.take("LBRACE")
        items = []
        while not self.check("RBRACE", "EOF"):
            items.append(self.statement())
        self.take("RBRACE")
        return Node("block", (items,))

    def statement(self):
        start = self.peek()
        node = self._statement()
        node.line = start.line
        node.column = start.column
        return node

    def _statement(self):
        if self.match("TRY"):
            try_block = self.block()
            catch_name = None
            catch_block = None
            finally_block = None
            if self.match("CATCH"):
                catch_name = self.take("IDENT").value
                catch_block = self.block()
            if self.match("FINALLY"):
                finally_block = self.block()
            if catch_block is None and finally_block is None:
                tok = self.peek()
                raise HepError(f"try requires catch or finally at {tok.line}:{tok.column}")
            return Node("try", (try_block, catch_name, catch_block, finally_block))
        if self.match("THROW"):
            value = self.expression()
            self.take("BANG")
            return Node("throw", (value,))
        if self.match("BANG"):  # empty statement
            return Node("literal", (None,))
        if self.check("CONST", "VAR"):
            mutable = self.take().kind == "VAR"
            name = self.take("IDENT").value
            self.take("EQUAL")
            value = self.expression()
            self.take("BANG")
            return Node("declare", (name, value, mutable))
        if self.match("FN"):
            name = self.take("IDENT").value
            params = self.parameters()
            body = self.block()
            return Node("function_decl", (name, params, body))
        if self.match("BRING"):
            if self.check("STRING"):
                path = self.take("STRING").value
                self.take("BANG")
                return Node("bring_file", (path,))
            names = [self.take("IDENT").value]
            while self.match("COMMA"):
                names.append(self.take("IDENT").value)
            if self.match("ASSIGN"):
                module_name = self.take("IDENT").value
                self.take("BANG")
                return Node("bring_selective", (names, module_name))
            if len(names) != 1:
                raise HepError("Selective imports require '<- module'")
            self.take("BANG")
            return Node("bring_module", (names[0],))
        if self.match("CONTRACT"):
            name = self.take("IDENT").value
            self.take("LBRACE")
            signatures = []
            while not self.check("RBRACE", "EOF"):
                self.take("FN")
                method_name = self.take("IDENT").value
                params = self.parameters()
                self.take("BANG")
                signatures.append((method_name, len(params)))
            self.take("RBRACE")
            return Node("contract_decl", (name, signatures))
        is_abstract = bool(self.match("ABSTRACT"))
        if self.match("CLASSIFY"):
            name = self.take("IDENT").value
            parent = None
            contracts = []
            if self.match("EXTENDS"):
                parent = self.take("IDENT").value
            if self.match("IMPLEMENTS"):
                contracts.append(self.take("IDENT").value)
                while self.match("COMMA"):
                    contracts.append(self.take("IDENT").value)
            self.take("LBRACE")
            members = []
            while not self.check("RBRACE", "EOF"):
                visibility = "public"
                static = False
                abstract_member = False
                modifiers = True
                while modifiers:
                    if self.match("ABSTRACT"):
                        abstract_member = True
                    elif self.match("PUBLIC"):
                        visibility = "public"
                    elif self.match("PRIVATE"):
                        visibility = "private"
                    elif self.match("PROTECTED"):
                        visibility = "protected"
                    elif self.match("STATIC"):
                        static = True
                    else:
                        modifiers = False
                if self.match("FN"):
                    method_name = self.take("IDENT").value
                    params = self.parameters()
                    if abstract_member:
                        if not is_abstract:
                            raise HepError("Abstract methods can only appear in abstract classes")
                        if static:
                            raise HepError("Abstract static methods are not supported")
                        self.take("BANG")
                        members.append(("abstract_method", method_name, params, visibility, static))
                    else:
                        body = self.block()
                        members.append(("method", method_name, params, body, visibility, static))
                elif self.check("IDENT") and self.peek().value in ("get", "set"):
                    accessor = self.take("IDENT").value
                    if static:
                        raise HepError("Static accessors are not supported in v1.0")
                    property_name = self.take("IDENT").value
                    params = self.parameters()
                    if accessor == "get":
                        if params:
                            raise HepError("A getter cannot have parameters")
                        members.append(("getter", property_name, params, self.block(), visibility, False))
                    else:
                        if len(params) != 1:
                            raise HepError("A setter must have exactly one parameter")
                        members.append(("setter", property_name, params, self.block(), visibility, False))
                elif self.check("CONST", "VAR"):
                    mutable = self.take().kind == "VAR"
                    field_name = self.take("IDENT").value
                    self.take("EQUAL")
                    value = self.expression()
                    self.take("BANG")
                    members.append(("field", field_name, value, mutable, visibility, static))
                else:
                    tok = self.peek()
                    raise HepError(f"Expected class field or method at {tok.line}:{tok.column}")
            self.take("RBRACE")
            if is_abstract is False and any(m[0] == "abstract_method" for m in members):
                raise HepError("Abstract methods require an abstract class")
            return Node("class_decl", (name, parent, members, contracts, is_abstract))
        if self.check("IDENT") and self.t[self.i + 1].kind == "DOT" and self.t[self.i + 3].kind in (
            "ASSIGN", "EQUAL", "PLUS_ASSIGN", "MINUS_ASSIGN", "STAR_ASSIGN", "SLASH_ASSIGN", "MOD_ASSIGN"
        ):
            obj = Node("variable", (self.take("IDENT").value,))
            self.take("DOT")
            prop = Node("member", (obj, self.take("IDENT").value))
            assignment_op = self.take().kind
            value = self.expression()
            self.take("BANG")
            if assignment_op in ("ASSIGN", "EQUAL"):
                return Node("member_assign", (prop, value))
            return Node("member_compound_assign", (prop, assignment_op, value))
        if self.check("IDENT") and self.t[self.i + 1].kind == "LBRACKET":
            saved = self.i
            target = self.prefix()
            if target.kind == "index" and self.check("ASSIGN", "EQUAL", "PLUS_ASSIGN", "MINUS_ASSIGN", "STAR_ASSIGN", "SLASH_ASSIGN", "MOD_ASSIGN"):
                assignment_op = self.take().kind
                value = self.expression()
                self.take("BANG")
                if assignment_op in ("ASSIGN", "EQUAL"):
                    return Node("index_assign", (target, value))
                return Node("index_compound_assign", (target, assignment_op, value))
            self.i = saved
        if self.check("IDENT") and self.t[self.i + 1].kind in (
            "ASSIGN", "EQUAL", "PLUS_ASSIGN", "MINUS_ASSIGN",
            "STAR_ASSIGN", "SLASH_ASSIGN", "MOD_ASSIGN"
        ):
            name = self.take("IDENT").value
            assignment_op = self.take().kind
            value = self.expression()
            self.take("BANG")
            if assignment_op in ("ASSIGN", "EQUAL"):
                return Node("assign", (name, value))
            return Node("compound_assign", (name, assignment_op, value))
        if self.match("WHILE"):
            condition = self.expression()
            return Node("while", (condition, self.block()))
        if self.check("QUESTION"):
            self.take("QUESTION")
            condition = self.expression()
            branches = [(condition, self.block())]
            while self.match("COLON"):
                if self.match("QUESTION"):
                    next_condition = self.expression()
                    branches.append((next_condition, self.block()))
                else:
                    branches.append((None, self.block()))
                    break
            return Node("if", (branches,))
        if self.match("FOREACH"):
            name = self.take("IDENT").value
            self.take("FOREACH_ARROW")
            iterable = self.expression()
            return Node("foreach", (name, iterable, self.block()))
        if self.match("BREAK"):
            self.take("BANG")
            return Node("break", ())
        if self.match("CONTINUE"):
            self.take("BANG")
            return Node("continue", ())
        if self.match("RETURN"):
            value = None if self.check("BANG") else self.expression()
            self.take("BANG")
            return Node("return", (value,))
        if self.check("QUESTION"):
            self.take("QUESTION")
            condition = self.expression()
            body = self.block()
            branches = [(condition, body)]
            while self.match("COLON"):
                if self.match("QUESTION"):
                    cond = self.expression()
                    branches.append((cond, self.block()))
                else:
                    branches.append((None, self.block()))
                    break
            return Node("if", (branches,))
        expr = self.expression()
        self.take("BANG")
        return Node("expr_stmt", (expr,))

    def parameters(self):
        self.take("LPAREN")
        params = []
        optional_seen = False
        if not self.check("RPAREN"):
            while True:
                name = self.take("IDENT").value
                default = None
                if self.match("EQUAL"):
                    default = self.expression()
                    optional_seen = True
                elif optional_seen:
                    tok = self.peek()
                    raise HepError(f"Required parameter '{name}' cannot follow a default parameter at {tok.line}:{tok.column}")
                if any(existing == name for existing, _ in params):
                    raise HepError(f"Duplicate parameter: {name}")
                params.append((name, default))
                if not self.match("COMMA"):
                    break
        self.take("RPAREN")
        return params

    def expression(self, min_prec=0):
        left = self.prefix()
        while True:
            tok = self.peek()
            prec = self.PRECEDENCE.get(tok.kind, -1)
            if prec < min_prec:
                break
            op = self.take().kind
            right = self.expression(prec if op == "POWER" else prec + 1)
            left = Node("binary", (op, left, right))
        return left

    def prefix(self):
        if self.match("MINUS", "PLUS", "NOT", "BITNOT"):
            op = self.t[self.i - 1].kind
            return Node("unary", (op, self.expression(10)))
        if self.match("LAMBDA"):
            params = self.parameters()
            self.take("LAMBDA_ARROW")
            return Node("lambda", (params, self.expression()))
        if self.match("INT", "FLOAT", "STRING", "BOOL", "NULL"):
            return Node("literal", (self.t[self.i - 1].value,))
        if self.match("IDENT"):
            node = Node("variable", (self.t[self.i - 1].value,))
        elif self.match("LPAREN"):
            if self.check("RPAREN"):
                self.take("RPAREN")
                node = Node("tuple", ([],))
            else:
                first = self.expression()
                if self.match("COMMA"):
                    values = [first]
                    if not self.check("RPAREN"):
                        values.append(self.expression())
                        while self.match("COMMA"):
                            if self.check("RPAREN"):
                                break
                            values.append(self.expression())
                    self.take("RPAREN")
                    node = Node("tuple", (values,))
                else:
                    self.take("RPAREN")
                    node = first
        elif self.match("LBRACKET"):
            values = []
            if not self.check("RBRACKET"):
                values.append(self.expression())
                while self.match("COMMA"):
                    values.append(self.expression())
            self.take("RBRACKET")
            node = Node("list", (values,))
        elif self.match("LBRACE", "LMAP"):
            opening = self.t[self.i - 1].kind
            closing = "RMAP" if opening == "LMAP" else "RBRACE"
            pairs = []
            if not self.check(closing):
                while True:
                    key = self.expression()
                    self.take("COLON")
                    value = self.expression()
                    pairs.append((key, value))
                    if not self.match("COMMA"):
                        break
            self.take(closing)
            node = Node("map", (pairs,))
        elif self.match("LTUPLE"):
            values = []
            if not self.check("RTUPLE"):
                values.append(self.expression())
                while self.match("COMMA"):
                    values.append(self.expression())
            self.take("RTUPLE")
            node = Node("tuple", (values,))
        else:
            tok = self.peek()
            raise HepError(f"Expected expression at {tok.line}:{tok.column}")
        while True:
            if self.match("LPAREN"):
                args = []
                if not self.check("RPAREN"):
                    args.append(self.expression())
                    while self.match("COMMA"):
                        args.append(self.expression())
                self.take("RPAREN")
                node = Node("call", (node, args))
            elif self.match("LBRACKET"):
                index = self.expression()
                self.take("RBRACKET")
                node = Node("index", (node, index))
            elif self.match("DOT"):
                member_name = self.take("IDENT").value
                node = Node("member", (node, member_name))
            else:
                break
        return node

# ---------- Runtime ----------

class Environment:
    def __init__(self, parent=None):
        self.values = {}
        self.mutable = set()
        self.parent = parent
        self.imported_modules = set()

    def define(self, name, value, mutable=False):
        if name in self.values:
            raise HepError(f"Duplicate declaration: {name}")
        self.values[name] = value
        if mutable:
            self.mutable.add(name)

    def get(self, name):
        if name in self.values:
            return self.values[name]
        if self.parent:
            return self.parent.get(name)
        raise HepError(f"Undefined variable: {name}")

    def assign(self, name, value):
        if name in self.values:
            if name not in self.mutable:
                raise HepError(f"Cannot modify immutable binding: {name}")
            self.values[name] = value
            return
        if self.parent:
            self.parent.assign(name, value)
            return
        raise HepError(f"Undefined variable: {name}")

class ThrownValue(Exception):
    def __init__(self, value):
        self.value = value
        super().__init__(str(value))

class ReturnSignal(Exception):
    def __init__(self, value):
        self.value = value

class BreakSignal(Exception): pass
class ContinueSignal(Exception): pass

class Function:
    def __init__(self, params, body, closure, interpreter, expression=False):
        # Parameters are stored as (name, default-expression) pairs.
        self.params = params
        self.body = body
        self.closure = closure
        self.interpreter = interpreter
        self.expression = expression

    def call(self, args):
        required = sum(default is None for _, default in self.params)
        if len(args) < required or len(args) > len(self.params):
            raise HepError(f"Expected {required} to {len(self.params)} arguments, got {len(args)}")
        env = Environment(self.closure)
        for index, (name, default) in enumerate(self.params):
            if index < len(args):
                value = args[index]
            else:
                value = self.interpreter.eval_expr(default, env)
            env.define(name, value, True)
        try:
            if self.expression:
                return self.interpreter.eval_expr(self.body, env)
            self.interpreter.exec_node(self.body, env)
        except ReturnSignal as signal:
            return signal.value
        return None

class ContractSpec:
    def __init__(self, name, signatures):
        self.name = name
        self.signatures = signatures


class HepClass:
    def __init__(self, name, parent, members, interpreter, contracts=None, is_abstract=False):
        self.name = name
        self.parent = parent
        self.members = members
        self.interpreter = interpreter
        self.contracts = (parent.contracts if parent else []) + (contracts or [])
        self.is_abstract = is_abstract
        self.static_fields = {}
        self.static_mutable = set()
        self.static_visibility = {}
        self.static_methods = {}
        for member in members:
            if member[0] == "field" and member[5]:
                _, field_name, expr, mutable, visibility, _ = member
                local = Environment(interpreter.global_env)
                self.static_fields[field_name] = interpreter.eval_expr(expr, local)
                self.static_visibility[field_name] = (visibility, self)
                if mutable:
                    self.static_mutable.add(field_name)
            elif member[0] == "method" and member[5]:
                _, method_name, params, body, visibility, _ = member
                self.static_methods[method_name] = (Function(params, body, interpreter.global_env, interpreter), visibility, self)

        inherited_methods = {}
        if parent is not None:
            for member, owner in parent.all_members_with_owner():
                if member[0] in ("method", "abstract_method") and not member[-1]:
                    inherited_methods[member[1]] = member
        for member in members:
            if member[0] in ("method", "abstract_method") and not member[-1]:
                inherited_methods[member[1]] = member
        self.unimplemented_abstract = {m[1] for m in inherited_methods.values() if m[0] == "abstract_method"}
        for member in members:
            if member[0] == "method":
                self.unimplemented_abstract.discard(member[1])
        for contract in self.contracts:
            for method_name, arity in contract.signatures:
                implementation = inherited_methods.get(method_name)
                if implementation is None or implementation[0] != "method":
                    if not self.is_abstract:
                        raise HepError(f"Class {name} does not implement contract method: {method_name}")
                elif len(implementation[2]) != arity:
                    raise HepError(f"Contract method {method_name} expects {arity} parameters")
        if not self.is_abstract and self.unimplemented_abstract:
            raise HepError(f"Class {name} must implement abstract methods: {', '.join(sorted(self.unimplemented_abstract))}")

    def all_members_with_owner(self):
        inherited = self.parent.all_members_with_owner() if self.parent else []
        return inherited + [(member, self) for member in self.members]

    def is_subclass_of(self, other):
        current = self
        while current is not None:
            if current is other:
                return True
            current = current.parent
        return False

    def _check_access(self, name, visibility, owner, access_class):
        if visibility == "private" and access_class is not owner:
            raise HepError(f"Member '{name}' is private in {owner.name}")
        if visibility == "protected" and not (access_class and access_class.is_subclass_of(owner)):
            raise HepError(f"Member '{name}' is protected in {owner.name}")

    def get(self, name, access_class=None):
        current = self
        while current is not None:
            if name in current.static_fields:
                visibility, owner = current.static_visibility[name]
                self._check_access(name, visibility, owner, access_class)
                return current.static_fields[name]
            if name in current.static_methods:
                fn, visibility, owner = current.static_methods[name]
                self._check_access(name, visibility, owner, access_class)
                return BoundStaticMethod(fn, owner)
            current = current.parent
        raise HepError(f"Class {self.name} has no static member: {name}")

    def set(self, name, value, access_class=None):
        current = self
        while current is not None:
            if name in current.static_fields:
                visibility, owner = current.static_visibility[name]
                self._check_access(name, visibility, owner, access_class)
                if name not in current.static_mutable:
                    raise HepError(f"Cannot modify immutable static field: {name}")
                current.static_fields[name] = value
                return
            current = current.parent
        raise HepError(f"Class {self.name} has no static field: {name}")

    def call(self, args):
        if self.is_abstract or self.unimplemented_abstract:
            raise HepError(f"Cannot instantiate abstract class: {self.name}")
        instance = HepInstance(self)
        instance.initialize_fields()
        initializer = instance.get_method("init")
        if initializer is not None:
            BoundMethod(initializer[0], instance, initializer[2]).call(args)
        elif args:
            raise HepError(f"{self.name}() takes no arguments")
        return instance


class HepInstance:
    def __init__(self, klass):
        self.klass = klass
        self.fields = {}
        self.mutable_fields = set()
        self.field_visibility = {}
        self.methods = {}
        self.getters = {}
        self.setters = {}
        for member, owner in klass.all_members_with_owner():
            if member[0] == "getter":
                _, name, params, body, visibility, _ = member
                self.getters[name] = (Function(params, body, klass.interpreter.global_env, klass.interpreter), visibility, owner)
            elif member[0] == "setter":
                _, name, params, body, visibility, _ = member
                self.setters[name] = (Function(params, body, klass.interpreter.global_env, klass.interpreter), visibility, owner)
            elif member[0] == "method":
                _, name, params, body, visibility, static = member
                if not static:
                    self.methods[name] = (Function(params, body, klass.interpreter.global_env, klass.interpreter), visibility, owner)

    def initialize_fields(self):
        for member, owner in self.klass.all_members_with_owner():
            if member[0] == "field":
                _, name, expr, mutable, visibility, static = member
                if not static:
                    local = Environment(self.klass.interpreter.global_env)
                    local.define("this", self)
                    local.define("__class__", owner)
                    self.fields[name] = self.klass.interpreter.eval_expr(expr, local)
                    self.field_visibility[name] = (visibility, owner)
                    if mutable:
                        self.mutable_fields.add(name)

    def get_method(self, name, start_class=None):
        current = start_class or self.klass
        while current is not None:
            for member in current.members:
                if member[0] == "method" and member[1] == name and not member[5]:
                    _, _, params, body, visibility, _ = member
                    return (Function(params, body, current.interpreter.global_env, current.interpreter), visibility, current)
            current = current.parent
        return None

    def get(self, name, access_class=None):
        if name in self.getters:
            fn, visibility, owner = self.getters[name]
            self.klass._check_access(name, visibility, owner, access_class)
            return BoundMethod(fn, self, owner).call([])
        if name in self.fields:
            visibility, owner = self.field_visibility[name]
            self.klass._check_access(name, visibility, owner, access_class)
            return self.fields[name]
        if name in self.methods:
            fn, visibility, owner = self.methods[name]
            self.klass._check_access(name, visibility, owner, access_class)
            return BoundMethod(fn, self, owner)
        raise HepError(f"Object has no member: {name}")

    def set(self, name, value, access_class=None):
        if name in self.setters:
            fn, visibility, owner = self.setters[name]
            self.klass._check_access(name, visibility, owner, access_class)
            BoundMethod(fn, self, owner).call([value])
            return
        if name not in self.fields:
            raise HepError(f"Object has no field: {name}")
        visibility, owner = self.field_visibility[name]
        self.klass._check_access(name, visibility, owner, access_class)
        if name not in self.mutable_fields:
            raise HepError(f"Cannot modify immutable field: {name}")
        self.fields[name] = value


class BoundStaticMethod:
    def __init__(self, function, owner):
        self.function = function
        self.owner = owner

    def call(self, args):
        closure = Environment(self.function.closure)
        closure.define("__class__", self.owner)
        bound = Function(self.function.params, self.function.body, closure,
                         self.function.interpreter, self.function.expression)
        return bound.call(args)


class SuperProxy:
    def __init__(self, instance, parent_class, access_class):
        self.instance = instance
        self.parent_class = parent_class
        self.access_class = access_class

    def get(self, name):
        found = self.instance.get_method(name, self.parent_class)
        if found is None:
            raise HepError(f"Parent class has no method: {name}")
        fn, visibility, owner = found
        self.instance.klass._check_access(name, visibility, owner, self.access_class)
        return BoundMethod(fn, self.instance, owner)


class BoundMethod:
    def __init__(self, function, instance, owner=None):
        self.function = function
        self.instance = instance
        self.owner = owner or instance.klass

    def call(self, args):
        closure = Environment(self.function.closure)
        closure.define("this", self.instance)
        closure.define("__class__", self.owner)
        if self.owner.parent is not None:
            closure.define("super", SuperProxy(self.instance, self.owner.parent, self.owner))
        bound = Function(self.function.params, self.function.body, closure,
                         self.function.interpreter, self.function.expression)
        return bound.call(args)

class Interpreter:
    def __init__(self, base_dir=None):
        self.global_env = Environment()
        self.base_dir = Path(base_dir or Path.cwd())
        self.module_cache = {}
        self.module_loading = set()
        self.install_builtins()
        self.install_modules()

    def install_builtins(self):
        builtins = {
            "show": lambda *x: print(*x),
            "askin": lambda *x: input(*x),
            "showInline": lambda *x: print(*x, end=""),
            # Compatibility aliases for earlier He+ programs.
            "write": lambda *x: print(*x),
            "writeInline": lambda *x: print(*x, end=""),
            "print": lambda *x: print(*x),
            "str": str, "int": int, "float": float, "bool": bool,
            "len": len, "abs": abs, "sqrt": math.sqrt,
            "floor": math.floor, "ceil": math.ceil, "round": round,
            "min": min, "max": max, "pow": pow,
            "range": lambda a, b=None: list(range(a, b)) if b is not None else list(range(a)),
            "map": lambda f, xs: [f.call([x]) if isinstance(f, Function) else f(x) for x in xs],
            "filter": lambda f, xs: [x for x in xs if (f.call([x]) if isinstance(f, Function) else f(x))],
            "type": lambda x: type(x).__name__,
            "tuple": lambda *x: tuple(x[0]) if len(x) == 1 and isinstance(x[0], (list, tuple)) else tuple(x),
            "list": list,
        }
        for name, value in builtins.items():
            self.global_env.define(name, value)

    def install_modules(self):
        math_module = {name: getattr(math, name) for name in (
            "sqrt", "pow", "pi", "e", "sin", "cos", "tan", "floor", "ceil",
            "fabs", "factorial", "log", "log10", "degrees", "radians")}
        random_module = {
            "randint": _random.randint, "random": _random.random,
            "choice": _random.choice, "shuffle": lambda xs: (_random.shuffle(xs), xs)[1],
            "uniform": _random.uniform,
        }
        time_module = {"now": lambda: _time.time(), "sleep": _time.sleep,
                       "clock": lambda: _time.strftime("%Y-%m-%d %H:%M:%S")}
        text_module = {"upper": lambda x: str(x).upper(), "lower": lambda x: str(x).lower(),
                       "length": len, "replace": lambda x, a, b: str(x).replace(a, b),
                       "split": lambda x, sep=None: str(x).split(sep),
                       "join": lambda xs, sep="": str(sep).join(map(str, xs)),
                       "trim": lambda x: str(x).strip()}
        json_module = {"parse": _json.loads, "stringify": _json.dumps}
        statistics_module = {"mean": _statistics.mean, "median": _statistics.median,
                             "mode": _statistics.mode, "stdev": _statistics.stdev}
        file_module = {"read": lambda name: (self.base_dir / name).read_text(encoding="utf-8"),
                       "write": lambda name, content: (self.base_dir / name).write_text(str(content), encoding="utf-8"),
                       "exists": lambda name: (self.base_dir / name).is_file()}
        system_module = {"platform": _platform.system, "version": lambda: "1.0.0",
                        "python": _platform.python_version}
        convert_module = {"int": int, "float": float, "text": str, "bool": bool}
        path_module = {"join": lambda *parts: str(Path(*map(str, parts))),
                       "exists": lambda name: (self.base_dir / name).exists(),
                       "name": lambda name: Path(name).name,
                       "parent": lambda name: str(Path(name).parent)}
        collections_module = {"counter": lambda xs: dict(_collections.Counter(xs)),
                              "deque": _collections.deque}
        regex_module = {"search": lambda pattern, value: bool(_re.search(pattern, str(value))),
                        "findall": lambda pattern, value: _re.findall(pattern, str(value)),
                        "replace": lambda pattern, replacement, value: _re.sub(pattern, replacement, str(value))}
        modules = {"math": math_module, "random": random_module, "time": time_module,
                   "text": text_module, "json": json_module,
                   "statistics": statistics_module, "file": file_module,
                   "system": system_module, "convert": convert_module,
                   "path": path_module, "collections": collections_module,
                   "regex": regex_module}
        for name, value in modules.items():
            self.global_env.define(name, value)

    def truthy(self, value):
        return bool(value)

    def eval_expr(self, node, env):
        k, d = node.kind, node.data
        if k == "literal": return d[0]
        if k == "variable": return env.get(d[0])
        if k == "member":
            obj = self.eval_expr(d[0], env)
            name = d[1]
            access_class = None
            try:
                candidate = env.get("__class__")
                if isinstance(candidate, HepClass): access_class = candidate
            except HepError:
                pass
            if isinstance(obj, HepInstance): return obj.get(name, access_class)
            if isinstance(obj, HepClass): return obj.get(name, access_class)
            if isinstance(obj, SuperProxy): return obj.get(name)
            if isinstance(obj, dict): return obj[name]
            return getattr(obj, name)
        if k == "list": return [self.eval_expr(x, env) for x in d[0]]
        if k == "map": return {self.eval_expr(key, env): self.eval_expr(value, env) for key, value in d[0]}
        if k == "tuple": return tuple(self.eval_expr(x, env) for x in d[0])
        if k == "lambda": return Function(d[0], d[1], env, self, True)
        if k == "index":
            obj = self.eval_expr(d[0], env)
            idx = self.eval_expr(d[1], env)
            return obj[idx]
        if k == "call":
            callee = self.eval_expr(d[0], env)
            args = [self.eval_expr(x, env) for x in d[1]]
            if isinstance(callee, (Function, BoundMethod, BoundStaticMethod, HepClass)): return callee.call(args)
            if callable(callee): return callee(*args)
            raise HepError("Value is not callable")
        if k == "unary":
            op, value = d[0], self.eval_expr(d[1], env)
            return {"MINUS": lambda: -value, "PLUS": lambda: +value,
                    "NOT": lambda: not value, "BITNOT": lambda: ~value}[op]()
        if k == "binary":
            op, left_node, right_node = d
            left = self.eval_expr(left_node, env)
            if op == "AND": return self.eval_expr(right_node, env) if left else left
            if op == "OR": return left if left else self.eval_expr(right_node, env)
            right = self.eval_expr(right_node, env)
            operations = {
                "PLUS": operator.add, "MINUS": operator.sub,
                "STAR": operator.mul, "POWER": operator.pow, "SLASH": operator.truediv,
                "FLOORDIV": operator.floordiv, "MOD": operator.mod,
                "EQ": operator.eq, "NE": operator.ne,
                "APPROX": lambda a, b: math.isclose(a, b, rel_tol=1e-3, abs_tol=1e-9),
                "LT": operator.lt,
                "LE": operator.le, "GT": operator.gt, "GE": operator.ge,
                "IN": lambda a, b: a in b, "CONCAT": lambda a, b: str(a) + str(b),
                "BITAND": operator.and_, "BITOR": operator.or_,
                "BITXOR": operator.xor, "LSHIFT": operator.lshift,
                "RSHIFT": operator.rshift,
                "CARTESIAN": lambda a, b: [(x, y) for x in a for y in b],
                "PIPE": lambda a, f: f.call([a]) if isinstance(f, (Function, BoundMethod, BoundStaticMethod, HepClass)) else f(a),
            }
            if op not in operations: raise HepError(f"Unsupported operator: {op}")
            return operations[op](left, right)
        raise HepError(f"Unknown expression node: {k}")

    def exec_node(self, node, env):
        try:
            return self._exec_node(node, env)
        except (ReturnSignal, BreakSignal, ContinueSignal):
            raise
        except Exception as error:
            if isinstance(error, (ThrownValue, HepError)) and str(error).startswith("Line "):
                raise
            if isinstance(error, ThrownValue):
                raise
            raise HepError(f"Line {node.line}, column {node.column} [{node.kind}]: {type(error).__name__}: {error}") from error

    def _exec_node(self, node, env):
        k, d = node.kind, node.data
        if k == "try":
            try_block, catch_name, catch_block, finally_block = d
            try:
                self.exec_node(try_block, env)
            except (ReturnSignal, BreakSignal, ContinueSignal):
                raise
            except Exception as error:
                if catch_block is None:
                    raise
                local = Environment(env)
                message = error.value if isinstance(error, ThrownValue) else str(error)
                local.define(catch_name, message)
                self.exec_node(catch_block, local)
            finally:
                if finally_block is not None:
                    self.exec_node(finally_block, env)
        elif k == "throw":
            raise ThrownValue(self.eval_expr(d[0], env))
        elif k == "block":
            local = Environment(env)
            for item in d[0]:
                self.exec_node(item, local)
        elif k == "declare":
            name, expr, mutable = d
            env.define(name, self.eval_expr(expr, env), mutable)
        elif k == "assign":
            env.assign(d[0], self.eval_expr(d[1], env))
        elif k == "member_assign":
            target, value_expr = d
            obj = self.eval_expr(target.data[0], env)
            value = self.eval_expr(value_expr, env)
            access_class = None
            try:
                candidate = env.get("__class__")
                if isinstance(candidate, HepClass): access_class = candidate
            except HepError:
                pass
            if isinstance(obj, HepInstance): obj.set(target.data[1], value, access_class)
            elif isinstance(obj, HepClass): obj.set(target.data[1], value, access_class)
            elif isinstance(obj, dict): obj[target.data[1]] = value
            else: setattr(obj, target.data[1], value)
        elif k == "member_compound_assign":
            target, op, expr = d
            obj = self.eval_expr(target.data[0], env)
            name = target.data[1]
            current = obj.get(name) if isinstance(obj, (HepInstance, HepClass)) else getattr(obj, name)
            value = self.eval_expr(expr, env)
            operations = {"PLUS_ASSIGN": operator.add, "MINUS_ASSIGN": operator.sub,
                          "STAR_ASSIGN": operator.mul, "SLASH_ASSIGN": operator.truediv,
                          "MOD_ASSIGN": operator.mod}
            result = operations[op](current, value)
            if isinstance(obj, HepInstance): obj.set(name, result)
            elif isinstance(obj, HepClass): obj.set(name, result)
            else: setattr(obj, name, result)
        elif k == "bring_module":
            # Built-in modules are installed in the global environment already.
            env.get(d[0])
        elif k == "bring_selective":
            names, module_name = d
            module = env.get(module_name)
            if not isinstance(module, dict):
                raise HepError(f"{module_name} is not an importable module")
            for name in names:
                if name not in module:
                    raise HepError(f"Module {module_name} has no member {name}")
                try:
                    existing = env.get(name)
                except HepError:
                    existing = None
                if existing is module[name]:
                    continue
                if name in env.values:
                    raise HepError(f"Imported name already exists: {name}")
                env.define(name, module[name])
        elif k == "bring_file":
            path = (self.base_dir / d[0]).resolve()
            if not path.is_file():
                raise HepError(f"Module file not found: {path}")
            key = str(path)
            if key in env.imported_modules:
                return
            if key in self.module_loading:
                chain = " -> ".join(list(self.module_loading) + [key])
                raise HepError(f"Circular module import detected: {chain}")
            if key not in self.module_cache:
                self.module_loading.add(key)
                try:
                    module_env = Environment(self.global_env)
                    source = path.read_text(encoding="utf-8")
                    tree = Parser(Lexer(source).scan()).program()
                    previous_base = self.base_dir
                    self.base_dir = path.parent
                    try:
                        for item in tree.data[0]:
                            self.exec_node(item, module_env)
                    finally:
                        self.base_dir = previous_base
                    self.module_cache[key] = {
                        name: value for name, value in module_env.values.items()
                        if not name.startswith("_") and name not in self.global_env.values
                    }
                finally:
                    self.module_loading.remove(key)
            exports = self.module_cache[key]
            for name, value in exports.items():
                if name in env.values:
                    if env.values[name] is value:
                        continue
                    raise HepError(f"Imported name already exists: {name}")
                env.define(name, value)
            env.imported_modules.add(key)
        elif k == "contract_decl":
            name, signatures = d
            env.define(name, ContractSpec(name, signatures))
        elif k == "class_decl":
            name, parent_name, members, contract_names, is_abstract = d
            parent = env.get(parent_name) if parent_name else None
            if parent is not None and not isinstance(parent, HepClass):
                raise HepError(f"{parent_name} is not a class")
            contracts = []
            for contract_name in contract_names:
                contract = env.get(contract_name)
                if not isinstance(contract, ContractSpec):
                    raise HepError(f"{contract_name} is not a contract")
                contracts.append(contract)
            env.define(name, HepClass(name, parent, members, self, contracts, is_abstract))
        elif k == "index_assign":
            target, value_expr = d
            obj = self.eval_expr(target.data[0], env)
            index = self.eval_expr(target.data[1], env)
            obj[index] = self.eval_expr(value_expr, env)
        elif k == "index_compound_assign":
            target, op, value_expr = d
            obj = self.eval_expr(target.data[0], env)
            index = self.eval_expr(target.data[1], env)
            operations = {"PLUS_ASSIGN": operator.add, "MINUS_ASSIGN": operator.sub,
                          "STAR_ASSIGN": operator.mul, "SLASH_ASSIGN": operator.truediv,
                          "MOD_ASSIGN": operator.mod}
            obj[index] = operations[op](obj[index], self.eval_expr(value_expr, env))
        elif k == "compound_assign":
            name, op, expr = d
            current = env.get(name)
            value = self.eval_expr(expr, env)
            operations = {
                "PLUS_ASSIGN": operator.add,
                "MINUS_ASSIGN": operator.sub,
                "STAR_ASSIGN": operator.mul,
                "SLASH_ASSIGN": operator.truediv,
                "MOD_ASSIGN": operator.mod,
            }
            env.assign(name, operations[op](current, value))
        elif k == "expr_stmt":
            self.eval_expr(d[0], env)
        elif k == "function_decl":
            name, params, body = d
            fn = Function(params, body, env, self)
            env.define(name, fn)
        elif k == "if":
            for condition, body in d[0]:
                if condition is None or self.truthy(self.eval_expr(condition, env)):
                    self.exec_node(body, env)
                    break
        elif k == "while":
            condition, body = d
            while self.truthy(self.eval_expr(condition, env)):
                try: self.exec_node(body, env)
                except ContinueSignal: continue
                except BreakSignal: break
        elif k == "foreach":
            name, iterable, body = d
            for value in self.eval_expr(iterable, env):
                local = Environment(env)
                local.define(name, value)
                try: self.exec_node(body, local)
                except ContinueSignal: continue
                except BreakSignal: break
        elif k == "break": raise BreakSignal()
        elif k == "continue": raise ContinueSignal()
        elif k == "return":
            value = self.eval_expr(d[0], env) if d[0] is not None else None
            raise ReturnSignal(value)
        else: raise HepError(f"Unknown statement: {k}")

    def compile(self, source, source_name="<memory>"):
        """Lex and parse source without executing it."""
        tokens = Lexer(source).scan()
        tree = Parser(tokens).program()
        return CompiledProgram(tree=tree, source_name=str(source_name), token_count=len(tokens))

    def execute(self, program):
        """Execute a CompiledProgram in this interpreter's persistent environment."""
        if not isinstance(program, CompiledProgram):
            raise TypeError("execute() expects a CompiledProgram; use compile() first")
        # Top-level declarations remain in the interpreter environment so they
        # can be reused by imported modules and later interactive submissions.
        for item in program.tree.data[0]:
            self.exec_node(item, self.global_env)

    def run(self, source, source_name="<memory>"):
        """Convenience API: compile source, then execute it."""
        self.execute(self.compile(source, source_name))

def run_interactive():
    print("He+ 1.0.0 — Interactive mode")
    print("Enter He+ code directly. Press Enter on an empty line to run it.")
    print("Type :quit on an empty prompt to exit. Variables persist between submissions.\n")
    interpreter = Interpreter()
    while True:
        lines = []
        try:
            while True:
                prompt = "hep> " if not lines else "...  "
                line = input(prompt)
                if not lines and line.strip() == ":quit":
                    return
                if line == "" and lines:
                    break
                if line == "" and not lines:
                    continue
                lines.append(line)
            source = "\n".join(lines)
            if source.strip():
                interpreter.run(source)
        except ThrownValue as error:
            print(f"He+ uncaught throw: {error.value}", file=sys.stderr)
        except (HepError, OSError, TypeError, ValueError, IndexError, ZeroDivisionError, KeyError) as error:
            print(f"He+ error: {error}", file=sys.stderr)
        except EOFError:
            print("\nLeaving He+.")
            return


def _print_help():
    print("""He+ 1.0 — Command-line tools

Usage:
  hep new <project-name>       Create a He+ project
  hep run [file.hep]           Run a program (defaults to main.hep or hello.hep)
  hep check <file.hep>         Check syntax without executing
  hep version                  Show the language version
  hep help                     Show this help
  hep                           Start interactive mode

The same commands can be run with: py hep_v10.py <command> ...
""")


def _project_root(path):
    """Find the nearest directory containing hep.project, otherwise use path."""
    current = Path(path).resolve()
    if current.is_file():
        current = current.parent
    for candidate in (current, *current.parents):
        if (candidate / "hep.project").is_file():
            return candidate
    return current


def _new_project(name):
    project_path = Path(name).expanduser()
    if project_path.exists():
        raise HepError(f"Cannot create project: '{project_path}' already exists")
    if not project_path.name or project_path.name in (".", ".."):
        raise HepError("Project name must be a valid folder name")
    project_path.mkdir(parents=True)
    (project_path / "modules").mkdir()
    (project_path / "packages").mkdir()
    safe_name = project_path.name
    manifest = {
        "name": safe_name,
        "language": "He+",
        "language_version": "1.0",
        "entry": "main.hep",
        "project_format": 1,
    }
    (project_path / "hep.project").write_text(
        _json.dumps(manifest, indent=4) + "\n", encoding="utf-8"
    )
    (project_path / "main.hep").write_text(
        'show("Hello from He+!")!\n', encoding="utf-8"
    )
    print(f"Created He+ project: {project_path}")
    print("Next: cd into the project folder and run: py hep_v10.py run")


def _resolve_run_file(filename=None):
    if filename:
        path = Path(filename).expanduser().resolve()
    else:
        root = _project_root(Path.cwd())
        manifest_path = root / "hep.project"
        if manifest_path.is_file():
            try:
                manifest = _json.loads(manifest_path.read_text(encoding="utf-8"))
                if not isinstance(manifest, dict):
                    raise HepError("Invalid hep.project: the root value must be an object")
                entry = manifest.get("entry", "main.hep")
                if not isinstance(entry, str) or not entry.lower().endswith(".hep"):
                    raise HepError("Project entry must be a .hep file")
                path = (root / entry).resolve()
                if root not in path.parents and path != root:
                    raise HepError("Project entry must stay inside the project folder")
            except _json.JSONDecodeError as error:
                raise HepError(f"Invalid hep.project: {error}") from error
        else:
            path = (root / "hello.hep").resolve()
    if path.suffix.lower() != ".hep":
        raise HepError("He+ source files must use the .hep extension")
    if not path.is_file():
        raise HepError(f"He+ source file not found: {path}")
    return path


def main():
    args = sys.argv[1:]
    if not args:
        run_interactive()
        return

    command = args[0].lower()
    if command in ("--version", "-v", "version"):
        print("He+ 1.0.0")
        return
    if command in ("--help", "-h", "help"):
        _print_help()
        return

    try:
        if command == "new":
            if len(args) != 2:
                print("Usage: hep new <project-name>", file=sys.stderr)
                sys.exit(2)
            _new_project(args[1])
            return

        if command in ("run", "check"):
            if command == "check" and len(args) != 2:
                print("Usage: hep check <file.hep>", file=sys.stderr)
                sys.exit(2)
            if command == "run" and len(args) > 2:
                print("Usage: hep run [file.hep]", file=sys.stderr)
                sys.exit(2)
            path = _resolve_run_file(args[1] if len(args) == 2 else None)
            source = path.read_text(encoding="utf-8")
            interpreter = Interpreter(base_dir=path.parent)
            program = interpreter.compile(source, str(path))
            if command == "check":
                print(f"He+ check passed: {path.name} ({program.token_count} tokens)")
            else:
                interpreter.execute(program)
            return

        print(f"Unknown command: {command}. Use 'hep help'.", file=sys.stderr)
        sys.exit(2)
    except ThrownValue as error:
        print(f"He+ uncaught throw: {error.value}", file=sys.stderr)
        sys.exit(1)
    except (HepError, OSError, TypeError, ValueError, IndexError, ZeroDivisionError, KeyError) as error:
        print(f"He+ error: {error}", file=sys.stderr)
        sys.exit(1)

if __name__ == "__main__":
    main()
