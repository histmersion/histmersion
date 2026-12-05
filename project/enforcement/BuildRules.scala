package histmersion.enforcement

object BuildRules {
  val ids: Seq[String] =
    Seq(
      "E-GRAPH",
      "E-LIB",
      "E-ALTERNATIVE",
      "E-MIG",
      Formatting.ruleId,
      AssetComments.ruleId,
      Stylesheet.ruleId,
      PluginScan.ruleId
    )
}
