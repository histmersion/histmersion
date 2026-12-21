# 0041. The refactor tools read the project's own SemanticDB and back off where Scala 3 refuses an edit

- Status: historical on next; the old tooling has nothing left to govern ([target design](https://github.com/histmersion/histmersion/blob/next/rewrite/design/README.md#adrs-the-design-inherits-unchanged))
- Date: 2026-11-29

## Context

Mechanical rewrites are Scalafix rules and scripts under `tools/refactor/`. Scalafix runs on Scala 2.13 over a Scala 3
codebase; it reads SemanticDB and class files, both of which lose information Scala 3 has, and Scala 3 itself refuses
or crashes on some edits a rule would make. Each rule below works around one such limit.

## Decision

**Reading symbols**
- The inventory reads the symbol information of every current SemanticDB document under the project's roots (a
  document counts only when its md5 matches the source on disk). Scalafix's own symbol table reads class files, which
  lose Scala 3 opaque aliases across files and carry no signature Scalafix (2.13) reads for a Scala 3 library: Magnum's
  writes are named by symbol. Outside the project's SemanticDB, Scalafix's table still gives a result's class.
- Scalafix keeps the document it loaded behind a private accessor, read reflectively to tell a stale SemanticDB (its
  md5 differs from the file); a document it cannot read is taken as current.
- Scalafix is given the SemanticDB roots of the build's Scala version; otherwise it reads the first on the class path,
  which may describe an older text (a `scala-<older>` directory).
- Scala 3 records no symbol for some import selectors, no occurrence for package names in imports and none for a path
  in a derives clause: the path is compared as a package, or looked up in the project index by path when every
  qualifier is a package and the package has exactly one type of that name.
- `scala.Predef.String` is `java.lang.String`; an export forwarder `X().` is the member `X.` it replaces (SemanticDB
  marks every forwarder as a method); an assignment to a var is recorded as the setter `v_=` when the var's class is
  compiled in the same run and as the var `v` when it is read from TASTy, and both are the same var.
- The compiler reports 0-based columns.

**Edits Scala 3 refuses**
- An export of a member of the object the export stands in is refused ("already a member"); an alias of an alias is
  followed to its object, because an export forwarder cannot be re-exported; an export in a case class's companion
  suppresses the synthetic `apply` ("does not take parameters"). Such pairs stay.
- An export from another module's package (top-level newtypes) crashes the backend ("Error while emitting"), and one
  from the module's own package can break creator applications there: those stay unless `packageExports` allows the
  same-module ones. A singleton type of an export forwarder crashes the backend too, so a pair that stays never points
  at one that becomes a forwarder.
- An enum case's own signature cannot refer to the enum's members ("illegal reference … from enum case"), and in an
  enum body the cases are visible like an import, so a same-named definition further out makes them ambiguous: names
  there are not shortened.
- `qualified-round.py` backs off rather than guessing: errors only in files no edit touched (zinc can leave a companion
  half-known, "object X does not take parameters") are decided by a clean build of those projects; a backend crash
  names a class only, so the edits inside that object are backed off; an export that changes typing order where no edit
  is (a lost case-class apply, a cycle) backs off the exports whose owner path names an identifier of the failing line.

## Consequences

- A rewrite leaves some pairs and names unchanged on purpose; a rerun after a compiler fix can take them.
- The two backend crashes are compiler bugs a minimal reproduction could report upstream.

## Code

`tools/refactor/` (`GuidelineInventory.scala`, `ReExportAliases.scala`, `ShortenQualified.scala`,
`SymbolOracle.scala`, `StrictEqualityRepair.scala`, `qualified-round.py`).
