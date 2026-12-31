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

object SeparationChecking {
  val flag: String = "-language:experimental.separationChecking"

  val deferred: Map[String, String] = Map(
    "server" -> ("the root's sources until they move to their server parts (rewrite/design/server-modules.md §7); " +
      "SessionKey's Java crypto arrays and WebPage's escaping asset bytes until C2"),
    "util-http-infra" -> "sttp request array argument and Content IArray reject fresh byte-array captures",
    "util-process-infra" -> "ProcessSession fork result: fresh.rd outlives its scope; Content IArray capture mismatch",
    "util-storage-infra" -> "IArray byte captures and Java String/Files array arguments reject fresh array captures",
    "boundary-db" -> "Magnum DbCodec.cols IArray captures and JDBC createArrayOf fluid array capture mismatch",
    "wire-kernel" -> "Kindlings decoder: Cannot call update method update of _seen; its capture set is read-only",
    "wire-kernel-js" -> "Kindlings decoder: Cannot call update method update of _seen; its capture set is read-only",
    "personal-infra" -> "Magnum DbCodec derivation: IArray capture mismatch (DbCodec.scala:633,729)",
    "util-identity-infra" -> "Magnum DbCodec derivation: IArray capture mismatch (DbCodec.scala:633,729)",
    "util-jobs-infra" -> "Magnum DbCodec derivation: IArray capture mismatch (DbCodec.scala:633,729)"
  )

  def enabled(part: Part): Boolean = part.kind match {
    case PartKind.Kernel | PartKind.Model | PartKind.Infra | PartKind.Wire | PartKind.Surface | PartKind.Config |
        PartKind.Verified | PartKind.Boundary | PartKind.Format | PartKind.Runtime | PartKind.Client =>
      !deferred.contains(part.id)
    case _ => false
  }

  def flags(part: Part): Seq[String] = if enabled(part) then Seq(flag) else Seq.empty
}

object PluginSafety {
  val safe: String = "-language:experimental.safe"
  val separation: String = "-language:experimental.separationChecking"

  def applies(part: Part): Boolean =
    part.kind == PartKind.Plugin ||
      (part.kind == PartKind.Upstream && Architecture.plugins
        .filter(_.kind == PartKind.Plugin)
        .exists(_.dependsOn.contains(part.id)))

  def main(part: Part): Seq[String] = if applies(part) then Seq(safe, separation) else Seq.empty
  def test(part: Part): Seq[String] =
    if applies(part) then Seq(separation) else Seq.empty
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

  val timeout: String = "600s"

  val timeouts: Seq[String] =
    (mainNamespaces ++ closedNamespaces ++ testNamespaces).map(ns => s"-Xmacro-settings:$ns.timeout=$timeout")

  def main(part: Part): Seq[String] =
    mainNamespaces.flatMap(namespace(_, part.derivationScopes)) ++
      (closedNamespaces ++ testNamespaces).flatMap(namespace(_, Seq.empty)) ++ timeouts

  def test(part: Part): Seq[String] =
    mainNamespaces.flatMap(namespace(_, part.derivationScopes)) ++
      closedNamespaces.flatMap(namespace(_, Seq.empty)) ++
      testNamespaces.flatMap(namespace(_, Seq("com.histmersion"))) ++ timeouts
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
    "-Wconf:id=E235:e",
    "-Wconf:msg=^Missing symbol position \\(defaulting to position 0\\)\\x3a method [A-Za-z_$][A-Za-z0-9_$]*(\\nThis is a compiler bug\\. Please report it\\.)?$:s"
  )

  val explicitNulls: Seq[String] = Seq("-Yexplicit-nulls")

  def derivesJsonCodecs(part: Part): Boolean = part.libraries.contains(Libraries.jsonDerivation)

  def nullsExplicit(part: Part): Boolean = part.kind != PartKind.CompilerPlugin && !derivesJsonCodecs(part)

  def common(part: Part): Seq[String] =
    strict ++ (if nullsExplicit(part) then explicitNulls else Seq.empty) ++ CaptureChecking.flags(
      part
    ) ++ SeparationChecking.flags(part)

  def rules(part: Part, configuration: String): Seq[String] =
    if part.rulesPlugin then
      Seq(
        "-Xplugin-require:histmersion",
        s"-P:histmersion:area=${part.area}",
        s"-P:histmersion:part=${part.kind.id}",
        s"-P:histmersion:configuration=$configuration",
        s"-P:histmersion:roots=${part.roots.mkString(";")}"
      )
    else Seq.empty

  def main(part: Part): Seq[String] =
    if part.kind == PartKind.ThirdParty then Seq.empty
    else common(part) ++ PluginSafety.main(part) ++ DerivationPolicy.main(part) ++ rules(part, "main")

  def test(part: Part): Seq[String] =
    if part.kind == PartKind.ThirdParty then Seq.empty
    else common(part) ++ PluginSafety.test(part) ++ DerivationPolicy.test(part) ++ rules(part, "test")
}
