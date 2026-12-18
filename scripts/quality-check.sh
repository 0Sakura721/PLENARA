#!/usr/bin/env bash
# PLENARA quality guard checks (see PLAN.md "测试制度"). Text-only, no build
# dependency. Exit 1 if any rule has a non-allowlisted hit.
#
# Rules:
#   a. Duplicate top-level declarations in the same package directory
#      (fun/class/interface/object/val/var/typealias). Extension receiver is
#      part of the key, so `fun Modifier.foo()` and `fun String.foo()` differ.
#      `private` top-level declarations are file-scoped, so they only clash
#      within the same file. Overloads (same receiver+name, different params)
#      are intentionally flagged too: past copy-paste duplicates broke the
#      build, so a deliberate overload must be allowlisted with a reason.
#      "Top-level" is decided by brace/paren depth, not indentation: several
#      files in this repo are dedented (constructor params and locals sit in
#      column 0), so column-0 alone false-positives.
#   b. Bare `IconChip` is banned (single-char chip removed in v0.11.0).
#      Word-boundary match: `PIconChip` / `CardIconChip` are fine.
#   c. Same named argument twice on one line within the same call/group
#      (e.g. `foo(alpha = 1, alpha = 2)`). Different nested calls on the
#      same line do not clash; `==`/`>=`/`<=`/`!=`, type-annotated defaults
#      (`x: Int = 1`), property assignments (`obj.x = 1`) and val/var
#      declaration lines are excluded.
#   d. Nested block-comment hazard: `/*` inside a comment. Kotlin block
#      comments nest, so a mime pattern like `image/*` written inside a
#      comment opens a nested comment and swallows following code. String
#      literals such as "image/*" in code are fine and not flagged.
#   e. Known misuse patterns: `invokeOnCancellation` (any use must be
#      reviewed and allowlisted) and CharSequence `sumOf` heuristics
#      (string-literal receiver, CharSequence on the same line, or
#      `sumOf { it.code }`), which do not compile / mislead.
#   f. Hardcoded secrets: sk- tokens and friends, literal api_key/secret/
#      password assignments, Bearer tokens. Values are redacted in output.
#
# Allowlist: scripts/quality-allowlist.txt, one entry per line:
#   <repo-relative-file>:<extended-regex matched against the hit message>
#   *:pattern            matches any file
# Lines starting with # and blank lines are ignored. Every entry should
# carry a preceding comment explaining why the hit is intentional.
set -u
cd "$(dirname "$0")/.." || exit 2
SRC=app/src/main/java
ALLOW=scripts/quality-allowlist.txt
fail=0

if [ ! -d "$SRC" ]; then
  echo "quality-check: $SRC not found"
  exit 2
fi

tmp=$(mktemp -d) || exit 2
trap 'rm -rf "$tmp"' EXIT
hits="$tmp/hits.tsv"
: > "$hits"

# ---------------------------------------------------------------------------
# Scanner for rules a, c, d. POSIX awk (mawk-compatible): a small Kotlin
# lexer tracking code/string/raw-string/block-comment state, brace/paren
# depth, string-template frames and call-group nesting. Emits TSV hits:
#   rule <TAB> file <TAB> line <TAB> message
# Known limits: raw-string templates containing """ and other pathological
# nesting are not modelled; the compiler remains the source of truth.
# ---------------------------------------------------------------------------
cat > "$tmp/scan.awk" <<'AWK'
function dirname(p,   q) { q = p; sub(/\/[^\/]*$/, "", q); return q }
function emit(rule, msg) {
  gsub(/\t/, " ", msg)
  printf "%s\t%s\t%d\t%s\n", rule, FILENAME, FNR, msg
}
function is_ident_start(c) { return c ~ /[A-Za-z_]/ }
function is_ident(c) { return c ~ /[A-Za-z0-9_]/ }
function is_keyword(w) {
  return w ~ /^(val|var|fun|class|object|interface|if|else|when|for|while|do|return|throw|try|catch|finally|import|package|is|as|in|out|reified|suspend|inline|operator|infix|tailrec|external|private|internal|public|protected|abstract|open|final|sealed|data|enum|value|annotation|inner|lateinit|const|override|break|continue|this|super|null|true|false|by|get|set|init|constructor|companion|typealias|where)$/
}
# Parse a top-level declaration from the stripped code text of the line.
# Returns key name (receiver.name for extensions) or "" if not a declaration.
# Sets globals decl_private.
function parse_decl(code,   s, mods, kind, rest, i, c, adepth, pdepth, name, w) {
  s = code
  sub(/^[ \t]+/, "", s)
  # Leading annotations on the same line: @Foo, @Foo(args), @a.b.Foo
  while (substr(s, 1, 1) == "@") {
    if (!match(s, /^@[A-Za-z_][A-Za-z0-9_.]*/)) break
    s = substr(s, RLENGTH + 1)
    sub(/^[ \t]+/, "", s)
    if (substr(s, 1, 1) == "(") {
      pdepth = 0
      for (i = 1; i <= length(s); i++) {
        c = substr(s, i, 1)
        if (c == "(") pdepth++
        else if (c == ")") { pdepth--; if (pdepth == 0) break }
      }
      s = substr(s, i + 1)
      sub(/^[ \t]+/, "", s)
    }
  }
  mods = ""
  # Modifiers, only when followed by another modifier or a declaration kind
  # (so `val data = 1` does not eat the name).
  while (match(s, /^(private|internal|public|protected|abstract|open|final|sealed|data|enum|value|annotation|inner|suspend|inline|operator|infix|tailrec|external|lateinit|const|override)[ \t]+/)) {
    w = substr(s, 1, RLENGTH)
    rest = substr(s, RLENGTH + 1)
    if (rest !~ /^(private|internal|public|protected|abstract|open|final|sealed|data|enum|value|annotation|inner|suspend|inline|operator|infix|tailrec|external|lateinit|const|override|fun|class|interface|object|val|var|typealias)[ \t]/) break
    mods = mods w
    s = rest
  }
  decl_private = (mods ~ /(^|[ \t])private[ \t]/)
  if (!match(s, /^(fun[ \t]+interface|class|interface|object|fun|val|var|typealias)[ \t]+/)) return ""
  kind = substr(s, 1, RLENGTH)
  rest = substr(s, RLENGTH + 1)
  sub(/^[ \t]+/, "", rest)
  if (substr(rest, 1, 1) == "(") return ""  # destructuring: val (a, b) = ...
  # Strip leading type parameters: fun <T> List<T>.foo()
  if (substr(rest, 1, 1) == "<") {
    adepth = 0
    for (i = 1; i <= length(rest); i++) {
      c = substr(rest, i, 1)
      if (c == "<") adepth++
      else if (c == ">") { adepth--; if (adepth == 0) break }
    }
    rest = substr(rest, i + 1)
    sub(/^[ \t]+/, "", rest)
  }
  # Name part: up to top-level ( : = { or whitespace, honouring <> nesting
  # and backtick-quoted names.
  name = ""; adepth = 0
  for (i = 1; i <= length(rest); i++) {
    c = substr(rest, i, 1)
    if (c == "`") {
      # consume through closing backtick
      name = name c; i++
      while (i <= length(rest) && substr(rest, i, 1) != "`") { name = name substr(rest, i, 1); i++ }
      if (i <= length(rest)) name = name "`"
      continue
    }
    if (c == "<") adepth++
    else if (c == ">") adepth--
    else if (adepth == 0 && (c == "(" || c == ":" || c == "=" || c == "{" || c == " " || c == "\t")) break
    name = name c
  }
  if (name == "") return ""
  # Plain (non-extension) generic declaration: class Foo<T> keys as Foo.
  if (name !~ /\./) sub(/<.*>$/, "", name)
  gsub(/[ \t]/, "", name)
  return name
}
FNR == 1 {
  sp = 1; stack[1] = "code"; tmpl[1] = 0; tdepth[1] = 0; bdepth = 0
  braceDepth = 0; parenDepth = 0; gsp = 0; gcounter = 0; prevSig = ""
}
{
  line = $0
  startBrace = braceDepth; startParen = parenDepth; startSp = sp
  code = ""
  dReported = 0
  # Per-line named-argument counts, keyed by group id + name.
  delete argCount; delete argName
  n = length(line); i = 1
  while (i <= n) {
    mode = stack[sp]
    c = substr(line, i, 1)
    c2 = substr(line, i, 2)
    if (mode == "block") {
      if (c2 == "/*") {
        bdepth++
        if (!dReported) { emit("d", "nested /* inside block comment (Kotlin block comments nest): " line); dReported = 1 }
        i += 2
      } else if (c2 == "*/") {
        bdepth--; i += 2
        if (bdepth == 0) { sp--; code = code " "; prevSig = " " }
      } else i++
      continue
    }
    if (mode == "raw") {
      if (c == "\"") {
        # Quote run: last three quotes close the raw string, any before
        # them are content (e.g. a regex ending in a quote: ..."""" ).
        j = i; while (j <= n && substr(line, j, 1) == "\"") j++
        if (j - i >= 3) { sp--; prevSig = "\""; i = j } else i = j
      } else i++
      continue
    }
    if (mode == "string") {
      if (c == "\\") { i += 2; continue }
      if (c == "\"") { sp--; prevSig = "\""; i++; continue }
      if (c2 == "${") {
        sp++; stack[sp] = "code"; tmpl[sp] = 1; tdepth[sp] = 0
        gcounter++; gsp++; gstack[gsp] = gcounter
        code = code "${"; prevSig = "{"; i += 2; continue
      }
      if (c == "$" && is_ident_start(substr(line, i + 1, 1))) {
        i += 2; while (i <= n && is_ident(substr(line, i, 1))) i++
        continue
      }
      i++; continue
    }
    # mode == code
    if (c2 == "//") {
      comment = substr(line, i + 2)
      if (!dReported && comment ~ /\/\*([^*]|$)/) {
        emit("d", "/* inside line comment (nested block-comment hazard): " line); dReported = 1
      }
      break
    }
    if (c2 == "/*") {
      sp++; stack[sp] = "block"; tmpl[sp] = 0; bdepth = 1
      code = code " "; i += 2; continue
    }
    if (substr(line, i, 3) == "\"\"\"") {
      sp++; stack[sp] = "raw"; tmpl[sp] = 0
      code = code "\"\""; i += 3; continue
    }
    if (c == "\"") {
      sp++; stack[sp] = "string"; tmpl[sp] = 0
      code = code "\"\""; i++; continue
    }
    if (c == "'") {
      # Char literal 'x' / '\n' / 'A'; otherwise a stray apostrophe.
      if (substr(line, i + 1, 1) == "\\" && substr(line, i + 2, 1) == "u" && substr(line, i + 7, 1) == "'") {
        code = code "' '"; prevSig = "'"; i += 8; continue
      }
      if (substr(line, i + 1, 1) == "\\" && substr(line, i + 3, 1) == "'") {
        code = code "' '"; prevSig = "'"; i += 4; continue
      }
      if (substr(line, i + 2, 1) == "'" && substr(line, i + 1, 1) != "'") {
        code = code "' '"; prevSig = "'"; i += 3; continue
      }
      code = code c; prevSig = c; i++; continue
    }
    if (is_ident_start(c) || c == "`") {
      j = i
      if (c == "`") { j++; while (j <= n && substr(line, j, 1) != "`") j++; j++ }
      else while (j <= n && is_ident(substr(line, j, 1))) j++
      word = substr(line, i, j - i)
      # Rule c lookahead: word [spaces] = (but not == or =>)
      k = j; while (k <= n && (substr(line, k, 1) == " " || substr(line, k, 1) == "\t")) k++
      if (substr(line, k, 1) == "=" && substr(line, k + 1, 1) != "=" && substr(line, k + 1, 1) != ">" \
          && prevSig != ":" && prevSig != "." && !is_keyword(word)) {
        gid = (gsp > 0 ? gstack[gsp] : 0)
        key = gid SUBSEP word
        argCount[key]++; argName[key] = word
      }
      code = code word; prevSig = substr(word, length(word), 1); i = j; continue
    }
    if (c ~ /[0-9]/) {
      j = i; while (j <= n && substr(line, j, 1) ~ /[0-9A-Za-z_.]/) j++
      code = code substr(line, i, j - i); prevSig = substr(line, j - 1, 1); i = j; continue
    }
    if (c == "{" || c == "(" || c == "[") {
      if (c == "{") { braceDepth++; if (tmpl[sp]) tdepth[sp]++ }
      if (c == "(") parenDepth++
      gcounter++; gsp++; gstack[gsp] = gcounter
      code = code c; prevSig = c; i++; continue
    }
    if (c == "}" || c == ")" || c == "]") {
      if (c == "}" && tmpl[sp] && tdepth[sp] == 0) {
        # End of string template: back to string mode.
        sp--; if (gsp > 0) gsp--
        code = code c; prevSig = "\""; i++; continue
      }
      if (c == "}") { braceDepth--; if (tmpl[sp]) tdepth[sp]-- }
      if (c == ")") parenDepth--
      if (gsp > 0) gsp--
      code = code c; prevSig = c; i++; continue
    }
    code = code c
    if (c != " " && c != "\t") prevSig = c
    i++
  }
  # A regular string cannot span lines outside a template; if one is still
  # open at EOL the source is invalid or we misparsed: resync by closing it.
  if (stack[sp] == "string") sp--
  # Rule c verdicts (val/var declaration lines excluded per spec).
  if (code !~ /^[ \t]*(val|var)[ \t]/) {
    for (key in argCount) {
      if (argCount[key] > 1)
        emit("c", "duplicate named argument '" argName[key] "' on one line: " line)
    }
  }
  # Rule a verdict: line started at top level in base code mode.
  if (startBrace == 0 && startParen == 0 && startSp == 1) {
    decl = parse_decl(code)
    if (decl != "") {
      scope = decl_private ? FILENAME : dirname(FILENAME)
      key = scope SUBSEP decl
      if (key in seen) {
        emit("a", "duplicate top-level declaration '" decl "' also declared at " seen[key])
      } else {
        seen[key] = FILENAME ":" FNR
      }
    }
  }
}
AWK

find "$SRC" -name '*.kt' -type f -print0 | sort -z | xargs -0 awk -f "$tmp/scan.awk" >> "$hits"

# ---------------------------------------------------------------------------
# Grep rules b, e, f. Appended in the same TSV format.
# ---------------------------------------------------------------------------
add_grep_hits() { # rule, message-prefix, grep-args...
  rule=$1; prefix=$2; shift 2
  grep -rn "$@" 2>/dev/null | while IFS= read -r hit; do
    file=${hit%%:*}; rest=${hit#*:}; lineno=${rest%%:*}; content=${rest#*:}
    printf '%s\t%s\t%s\t%s%s\n' "$rule" "$file" "$lineno" "$prefix" "$content" >> "$hits"
  done
  return 0
}

# b. Bare IconChip (word boundary; PIconChip/CardIconChip are the icon chips).
add_grep_hits b "bare IconChip is banned, use PIconChip: " \
  -wE 'IconChip' --include='*.kt' "$SRC"

# e. invokeOnCancellation: any use needs review + allowlist entry.
add_grep_hits e "invokeOnCancellation use must be reviewed/allowlisted: " \
  -wE 'invokeOnCancellation' --include='*.kt' "$SRC"
# e. CharSequence sumOf heuristics (does not compile on CharSequence).
add_grep_hits e "possible CharSequence sumOf misuse: " \
  -E '"[^"]*"\.sumOf|CharSequence.*\.sumOf|\.sumOf[[:space:]]*\{[[:space:]]*it\.code' \
  --include='*.kt' "$SRC"

# f. Hardcoded secrets. Values redacted: only the pattern class is reported.
add_secret_hits() { # label, pattern, [extra grep flags]
  grep -rnIE ${3:-} "$2" app/src/main 2>/dev/null | while IFS= read -r hit; do
    file=${hit%%:*}; rest=${hit#*:}; lineno=${rest%%:*}
    printf 'f\t%s\t%s\tpossible hardcoded secret [%s] (value redacted)\n' \
      "$file" "$lineno" "$1" >> "$hits"
  done
  return 0
}
add_secret_hits "sk-token" 'sk-[A-Za-z0-9_-]{16,}'
add_secret_hits "provider-token" 'ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}'
add_secret_hits "literal-credential" '(api[_-]?key|apikey|secret|password|passwd|access[_-]?token|auth[_-]?token)["]?[[:space:]]*[:=][[:space:]]*"[^"]{8,}"' -i
add_secret_hits "literal-credential" '(api[_-]?key|apikey|secret|password|passwd)[[:space:]]*:[[:space:]]*[A-Za-z]+[[:space:]]*=[[:space:]]*"[^"]{8,}"' -i
add_secret_hits "bearer-token" 'Bearer[[:space:]]+[A-Za-z0-9._-]{16,}'

# ---------------------------------------------------------------------------
# Allowlist filtering + per-rule report.
# ---------------------------------------------------------------------------
is_allowed() { # file message
  [ -f "$ALLOW" ] || return 1
  while IFS= read -r entry || [ -n "$entry" ]; do
    case "$entry" in ''|'#'*) continue ;; esac
    afile=${entry%%:*}
    [ "$afile" = "$entry" ] && continue
    apat=${entry#*:}
    if [ "$afile" = "*" ] || [ "$afile" = "$1" ]; then
      if printf '%s' "$2" | grep -qE -- "$apat"; then
        return 0
      fi
    fi
  done < "$ALLOW"
  return 1
}

report_rule() { # id title
  echo "== $1. $2 =="
  count=0; allowed=0
  while IFS="$(printf '\t')" read -r rule file lineno msg; do
    [ "$rule" = "$1" ] || continue
    if is_allowed "$file" "$msg"; then
      allowed=$((allowed + 1))
      echo "  allowlisted: $file:$lineno: $msg"
    else
      count=$((count + 1))
      echo "  $file:$lineno: $msg"
    fi
  done < "$hits"
  if [ "$count" -gt 0 ]; then
    echo "FAIL ($1): $count hit(s)"
    fail=1
  elif [ "$allowed" -gt 0 ]; then
    echo "PASS ($1): $allowed allowlisted hit(s)"
  else
    echo "PASS ($1)"
  fi
}

report_rule a "duplicate top-level declarations (same package dir)"
report_rule b "bare IconChip ban"
report_rule c "duplicate named argument on one line"
report_rule d "nested block-comment hazard (/* inside comment)"
report_rule e "invokeOnCancellation / CharSequence sumOf misuse"
report_rule f "hardcoded secrets"

if [ "$fail" -ne 0 ]; then
  echo "quality-check: FAILED"
  exit 1
fi
echo "quality-check: OK"
