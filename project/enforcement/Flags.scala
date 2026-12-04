package histmersion.enforcement

object CaptureChecking {
  val enabled: Boolean = true
  val onScalaJs: Boolean = true
  val requiresExperimental: Boolean = false

  def flags(part: Part): Seq[String] =
    if enabled && part.captureChecked then
      Seq(
        "-language:experimental.captureChecking"
      ) ++ (if requiresExperimental then Seq("-experimental") else Seq.empty)
    else Seq.empty
}

object DerivationPolicy {
  val mainNamespaces: Seq[String] = Seq("jsoniterDerivation", "tapirSchemaDerivation", "sconfigDerivation")
  val closedNamespaces: Seq[String] = Seq(
    "circeDerivation",
    "pureconfigDerivation",
    "avroDerivation",
    "yamlDerivation",
    "xmlDerivation",
    "ubjsonDerivation",
    "catsDerivation",
    "catsTaglessDerivation"
  )
  val testNamespaces: Seq[String] = Seq("scalacheckDerivation", "diffDerivation", "fastShowPrettyDerivation")

  private def namespace(ns: String, scopes: Seq[String]): Seq[String] =
    Seq(s"-Xmacro-settings:$ns.policy.enabled=opt-in", s"-Xmacro-settings:$ns.policy.optInByImport=false") ++
      (if scopes.isEmpty then Seq.empty else Seq(s"-Xmacro-settings:$ns.policy.allowedScopes=${scopes.mkString(";")}"))

  def main(part: Part): Seq[String] =
    mainNamespaces.flatMap(namespace(_, part.derivationScopes)) ++
      (closedNamespaces ++ testNamespaces).flatMap(namespace(_, Seq.empty))

  def test(part: Part): Seq[String] =
    mainNamespaces.flatMap(namespace(_, part.derivationScopes)) ++
      closedNamespaces.flatMap(namespace(_, Seq.empty)) ++
      testNamespaces.flatMap(namespace(_, Seq("com.histmersion")))
}

object Flags {
  val strict: Seq[String] = Seq(
    "-source:future",
    "-deprecation",
    "-feature",
    "-unchecked",
    "-language:strictEquality",
    "-Werror",
    "-Wall",
    "-Wunused:all",
    "-Wvalue-discard",
    "-Wnonunit-statement",
    "-Wimplausible-patterns",
    "-Wsafe-init",
    "-Wshadow:all",
    "-Wtostring-interpolated",
    "-Wrecurse-with-default",
    "-Winfer-union",
    "-Wenum-comment-discard",
    "-WunstableInlineAccessors",
    "-Wwrong-arrow",
    "-Xcheck-macros",
    "-Wconf:id=E165:e",
    "-Wconf:id=E235:e"
  )

  val explicitNulls: Seq[String] = Seq("-Yexplicit-nulls")

  def derivesJsonCodecs(part: Part): Boolean = part.libraries.contains(Libraries.jsonDerivation)

  def nullsExplicit(part: Part): Boolean = part.kind != PartKind.CompilerPlugin && !derivesJsonCodecs(part)

  def common(part: Part): Seq[String] =
    strict ++ (if nullsExplicit(part) then explicitNulls else Seq.empty) ++ CaptureChecking.flags(part)

  def rules(part: Part): Seq[String] =
    if part.rulesPlugin then
      Seq(
        "-Xplugin-require:histmersion",
        s"-P:histmersion:area=${part.area}",
        s"-P:histmersion:part=${part.kind.id}",
        s"-P:histmersion:roots=${part.roots.mkString(";")}"
      )
    else Seq.empty

  def main(part: Part): Seq[String] =
    if part.kind == PartKind.ThirdParty then Seq.empty
    else common(part) ++ DerivationPolicy.main(part) ++ rules(part)

  def test(part: Part): Seq[String] =
    if part.kind == PartKind.ThirdParty then Seq.empty
    else common(part) ++ DerivationPolicy.test(part) ++ rules(part)
}
