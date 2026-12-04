package com.histmersion.linting

class FeaturesSuite extends munit.FunSuite:

  test("a symbol's top-level owner is its first descriptor after the package; a top-level def keeps its own name"):
    assertEquals(
      Features.topLevel("com/histmersion/domain/library/sources/SourceRepo.find()."),
      Some("com/histmersion/domain/library/sources/SourceRepo.")
    )
    assertEquals(
      Features.topLevel("com/histmersion/domain/library/sources/Source#citekey."),
      Some("com/histmersion/domain/library/sources/Source#")
    )
    assertEquals(
      Features.topLevel("com/histmersion/domain/library/sources/Rules$package.score().(x)"),
      Some("com/histmersion/domain/library/sources/Rules$package.score().")
    )
    assertEquals(Features.topLevel("com/histmersion/domain/library/sources/"), None)
    assertEquals(Features.nameOf("com/histmersion/domain/library/sources/Rules$package.score()."), "score")
    assertEquals(Features.nameOf("com/histmersion/domain/library/sources/SourceRepo."), "SourceRepo")

  test("a domain package names its domain and feature; the domain's root has no feature; other packages none"):
    assertEquals(
      Features.unitOf("com.histmersion.domain.library.sources.referrers"),
      Some(Features.Feature("library", Some("sources")))
    )
    assertEquals(Features.unitOf("com.histmersion.domain.library"), Some(Features.Feature("library", None)))
    assertEquals(Features.unitOf("com.histmersion.domain"), None)
    assertEquals(Features.unitOf("com.histmersion.util.jobs"), None)
    assertEquals(Features.unitOf("com.histmersion.api.library.sources"), None)

  test("the package every user shares is the common prefix of theirs"):
    assertEquals(
      Features.commonPackage(List("com.histmersion.domain.library.sources", "com.histmersion.domain.library.search")),
      "com.histmersion.domain.library"
    )
    assertEquals(Features.commonPackage(List("com.histmersion.domain.library.sources")), "com.histmersion.domain.library.sources")

  private val sources = "com.histmersion.domain.library.sources"
  private val library = "com.histmersion.domain.library"

  test("a repository or a row wider than its feature is a finding, fixed to the package its users share"):
    val (message, fix) = Features.judge("SourceRepo", "", Some(sources), Some(sources)).get
    assertEquals(message, "SourceRepo is public: a repository or a row is private[sources] (or narrower), invisible outside its feature")
    assertEquals(fix, Some(sources))
    assertEquals(Features.judge("EdgeRow", library, Some(library), Some(sources)).map(_._2), Some(None))
    assertEquals(Features.judge("SourceRepo", sources, Some(sources), Some(sources)), None)
    assertEquals(Features.judge("SourceRepo", sources + ".sub", Some(sources + ".sub"), Some(sources)), None)

  test("a public definition only its domain names is package-private at the narrowest package of its users"):
    assertEquals(
      Features.judge("SourcePlan", "", Some(library), Some(sources)),
      Some("SourcePlan is public but only domain.library names it: private[library]" -> Some(library))
    )
    assertEquals(Features.judge("SourcePlan", library, Some(sources), Some(sources)).map(_._2), Some(Some(sources)))
    assertEquals(Features.judge("SourcePlan", "", None, Some(sources)), None)
    assertEquals(Features.judge("SourcePlan", sources, Some(sources), Some(sources)), None)

  import scala.meta.*

  private def parse(code: String): Source = dialects.Scala3(Input.VirtualFile("A.scala", code)).parse[Source].get

  private def definition(code: String): Tree = Tolerance.topLevelDefinitions(parse(code)).head

  test("the rewrite replaces the access modifier, or puts private[q] after the annotations"):
    def tokenAt(code: String) = Features.restrict(definition(code), sources)
    assert(tokenAt("package a\n\nfinal case class R(x: Int)\n").nonEmpty)
    assert(tokenAt("package a\n\n@tolerated(LintRule.Layer, \"why\")\nobject R\n").nonEmpty)
    assert(tokenAt("package a\n\nfinal private[library] case class R(x: Int)\n").nonEmpty)
    assertEquals(Features.qualifier(sources), "private[sources]")

  test("a qualifier is judged by what it selects; a surface may name controllers"):
    val tree = parse("object A:\n  val x = ApprovalService.Payload(json)\n")
    val qualifierName = tree.collect { case n @ Term.Name("ApprovalService") => n }.head
    assertEquals(Features.outermost(qualifierName).value, "Payload")
    val qualified = parse("object A:\n  def f(q: domain.library.search.Search.Query) = Search.run(q).size\n")
    def selectedBy(name: String) = Features.outermost(qualified.collect { case n: Name if n.value == name => n }.head).value
    assertEquals(selectedBy("Search"), "Query")
    assertEquals(selectedBy("run"), "run")

  test("an import names what the file uses; an export is judged by what it re-exports"):
    val tree = parse("import a.b.Search\nimport a.b.Search.run\nexport a.b.Search.*\nobject A:\n  val x = Search\n")
    def names(value: String) = tree.collect { case n: Name if n.value == value => n }
    assertEquals(names("Search").map(Features.inImportStatement), List(true, true, false, false))
    assertEquals(names("run").map(Features.inImportStatement), List(true))
    assertEquals(names("Search").map(Features.importOnly), List(true, true, false, false))
    val exports = parse("object A:\n  export a.b.Search.Query\n  export a.b.Search.{Query as Q}\n  val x = 1\n")
    assert(exports.collect { case n: Name if n.value == "Search" => n }.forall(Features.importOnly))
    assert(exports.collect { case n: Name if n.value == "Query" => n }.forall(n => !Features.importOnly(n)))
    val givens = parse("import a.b.Search.given\nimport a.b.Search.{run, given}\nobject A\n")
    assert(givens.collect { case n: Name if n.value == "Search" => n }.forall(n => !Features.importOnly(n)))
    assert(Features.surface("modules/server/src/main/scala/com/histmersion/domain/library/workflows/LibraryAgentTools.scala"))
    assert(Features.surface("modules/server/src/main/scala/com/histmersion/domain/library/LibraryRoutes.scala"))
    assert(!Features.surface("modules/server/src/main/scala/com/histmersion/domain/library/workflows/OaBacklog.scala"))

  import scala.meta.internal.semanticdb as s
  import s.SymbolInformation.{Kind, Property}

  private val root = "com/histmersion/domain/"
  private def cls(sym: String, kind: Kind, props: Property*)(parents: String*) =
    sym -> s.SymbolInformation(
      symbol = sym,
      kind = kind,
      properties = props.map(_.value).foldLeft(0)(_ | _),
      signature = s.ClassSignature(parents = parents.map(p => s.TypeRef(symbol = p)))
    )
  private val symbols: Map[String, s.SymbolInformation] = Map(
    cls(root + "library/sources/SourceService#", Kind.TRAIT)(),
    cls(root + "library/sources/SourceService.", Kind.OBJECT)(),
    cls(root + "library/sources/SourceService.Saved#", Kind.CLASS, Property.CASE)(),
    cls(root + "library/sources/SourceService.TargetType#", Kind.TYPE)(),
    cls(root + "library/sources/SourceService.TargetType().", Kind.METHOD)(),
    cls(root + "library/sources/SourceRepo.", Kind.OBJECT)(),
    cls(root + "library/sources/SourceRepairs#", Kind.CLASS)(),
    cls(root + "library/sources/SourceRepairs.", Kind.OBJECT)(),
    cls(root + "library/sources/Source#", Kind.CLASS, Property.CASE)(),
    cls(root + "library/sources/SourceReferrer#", Kind.TRAIT)(),
    cls(root + "library/sources/SourcesCarried.", Kind.OBJECT)(root + "library/sources/SourceReferrer#"),
    root + "library/search/Search." -> s.SymbolInformation(
      symbol = root + "library/search/Search.",
      kind = Kind.OBJECT,
      signature = s.ClassSignature(declarations = Some(s.Scope(symlinks = List(root + "library/search/Search.run()."))))
    ),
    cls(root + "library/search/Search.run().", Kind.METHOD)(),
    cls(root + "library/Citekey.", Kind.OBJECT)("com/histmersion/Newtype#")
  )
  private val info: Features.Info = symbols.get
  private val research = Features.Feature("research", Some("articles"))

  test("another feature's service, types, interfaces and contributions are open; its mechanisms are not"):
    def reach(from: Features.Feature, sym: String) = Features.crossing(from, root + sym, info).map(_._1)
    assertEquals(reach(research, "library/sources/SourceService#find()."), None)
    assertEquals(reach(research, "library/sources/SourceService.Saved#"), None)
    assertEquals(reach(research, "library/sources/SourceService.apply()."), Some("companion-of-service-trait"))
    assertEquals(reach(research, "library/sources/SourceService.TargetType().apply()."), None)
    assertEquals(reach(research, "library/sources/Source#citekey."), None)
    assertEquals(reach(research, "library/sources/SourceReferrer#"), None)
    assertEquals(reach(research, "library/sources/SourcesCarried."), None)
    assertEquals(reach(research, "library/Citekey."), None)
    assertEquals(reach(research, "library/sources/SourceRepo.find()."), Some("repo"))
    assertEquals(reach(research, "library/sources/SourceRepairs#run()."), Some("class"))
    assertEquals(reach(research, "library/search/Search.run()."), Some("functions"))
    assertEquals(reach(Features.Feature("library", Some("sources")), "library/sources/SourceRepo.find()."), None)
    assertEquals(reach(Features.Feature("library", None), "library/search/Search.run()."), None)
    assertEquals(reach(Features.Feature("library", Some("search")), "library/Citekey."), None)
