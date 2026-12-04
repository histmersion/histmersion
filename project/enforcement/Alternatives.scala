package histmersion.enforcement

import sbt.*

final case class Alternative(refused: Allowed, insteadUse: String)

object Alternatives {
  val all: Seq[Alternative] = Seq(
    Alternative(Allowed("io.circe", "circe-generic.*"), "kindlings-circe-derivation"),
    Alternative(
      Allowed("com.github.plokhotnyuk.jsoniter-scala", "jsoniter-scala-macros"),
      "kindlings-jsoniter-derivation"
    ),
    Alternative(Allowed("com.github.pureconfig", "pureconfig-generic.*"), "kindlings-pureconfig-derivation"),
    Alternative(Allowed("com.github.alexarchambault", "scalacheck-shapeless.*"), "kindlings-scalacheck-derivation"),
    Alternative(Allowed("io.github.martinhh", "scalacheck-derived"), "kindlings-scalacheck-derivation"),
    Alternative(Allowed("com.softwaremill.quicklens", "quicklens"), "kindlings-optics"),
    Alternative(Allowed("dev.optics", "monocle.*"), "kindlings-optics"),
    Alternative(Allowed("com.github.julien-truffaut", "monocle.*"), "kindlings-optics"),
    Alternative(Allowed("com.softwaremill.macwire", ".*"), "kindlings-di"),
    Alternative(Allowed("org.scalamock", ".*"), "no mocks: an InMemory twin (rewrite/design/dependencies.md §2)"),
    Alternative(Allowed("org.mockito", ".*"), "no mocks: an InMemory twin (rewrite/design/dependencies.md §2)"),
    Alternative(Allowed("com.github.jatcwang", "difflicious.*"), "kindlings-diff-derivation"),
    Alternative(Allowed("com.softwaremill.diffx", ".*"), "kindlings-diff-derivation"),
    Alternative(Allowed("com.sksamuel.avro4s", ".*"), "kindlings-avro-derivation"),
    Alternative(Allowed("org.typelevel", "kittens"), "kindlings-cats-derivation")
  )

  def refusal(module: ModuleID): Option[Alternative] = all.find(_.refused.admits(module))
}
