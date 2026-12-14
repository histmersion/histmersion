package histmersion.enforcement

import sbt.*

final case class Allowed(organization: String, name: String) {
  private val namePattern = name.r
  def admits(module: ModuleID): Boolean =
    module.organization == organization && namePattern.matches(Libraries.baseName(module.name))
}

final case class Library(name: String, modules: Seq[ModuleID], allowed: Seq[Allowed])

object Libraries {
  def baseName(artifact: String): String =
    artifact.replaceAll("(_sjs1|_native0\\.5)?_(3|2\\.13)$", "")

  private def kubuszok(module: String, extra: Allowed*): Library =
    Library(
      module,
      Seq("com.kubuszok" %% module % Versions.kindlings),
      Seq(
        Allowed("com.kubuszok", module),
        Allowed("com.kubuszok", "hearth.*"),
        Allowed(
          "com.kubuszok",
          "kindlings-derivation-commons|kindlings-macro-commons|kindlings-json-schema-config-macro-providers"
        )
      ) ++ extra
    )

  val scala: Library = Library(
    "scala",
    Seq.empty,
    Seq(
      Allowed("org.scala-lang", "scala3-library|scala-library|scala3-library_sjs1"),
      Allowed(
        "org.scala-js",
        "scalajs-library.*|scalajs-javalib.*|scalajs-scalalib.*|scalajs-test-bridge.*|scalajs-test-interface.*"
      ),
      Allowed("org.scala-js", "scalajs-dom")
    )
  )
  val iron: Library = Library(
    "iron",
    Seq("io.github.iltotore" %% "iron" % Versions.iron),
    Seq(Allowed("io.github.iltotore", "iron"))
  )
  val hearth: Library = Library(
    "hearth",
    Seq("com.kubuszok" %% "hearth" % Versions.hearth),
    Seq(Allowed("com.kubuszok", "hearth.*"))
  )
  val ox: Library = Library(
    "ox",
    Seq("com.softwaremill.ox" %% "core" % Versions.ox),
    Seq(Allowed("com.softwaremill.ox", ".*"), Allowed("com.softwaremill.jox", ".*"))
  )
  val optics: Library = kubuszok("kindlings-optics")
  val parser: Library = kubuszok("kindlings-parser")
  val jsoniter: Library = Library(
    "jsoniter-scala",
    Seq("com.github.plokhotnyuk.jsoniter-scala" %% "jsoniter-scala-core" % Versions.jsoniter),
    Seq(Allowed("com.github.plokhotnyuk.jsoniter-scala", "jsoniter-scala-core"))
  )
  val jsonDerivation: Library = kubuszok("kindlings-jsoniter-derivation")
  val schemaDerivation: Library = kubuszok("kindlings-tapir-schema-derivation")
  val ironIntegration: Library = kubuszok("kindlings-iron-integration")
  val jsonAst: Library = kubuszok("kindlings-jsoniter-json")
  val tapirCore: Library = Library(
    "tapir-core",
    Seq("com.softwaremill.sttp.tapir" %% "tapir-core" % Versions.tapir),
    Seq(
      Allowed("com.softwaremill.sttp.tapir", "tapir-core"),
      Allowed("com.softwaremill.sttp.model", ".*"),
      Allowed("com.softwaremill.sttp.shared", ".*"),
      Allowed("com.softwaremill.magnolia1_3", "magnolia"),
      Allowed("io.github.cquiroz", "scala-java-time.*|cldr-api|scala-java-locales"),
      Allowed("org.portable-scala", "portable-scala-reflect")
    )
  )
  val tapirJsoniter: Library = Library(
    "tapir-jsoniter-scala",
    Seq("com.softwaremill.sttp.tapir" %% "tapir-jsoniter-scala" % Versions.tapir),
    Seq(Allowed("com.softwaremill.sttp.tapir", "tapir-jsoniter-scala"))
  )
  val magnum: Library = Library(
    "magnum",
    Seq("com.augustnagro" %% "magnum" % Versions.magnum),
    Seq(Allowed("com.augustnagro", "magnum"))
  )
  val postgres: Library = Library(
    "postgresql",
    Seq("org.postgresql" % "postgresql" % Versions.postgres),
    Seq(Allowed("org.postgresql", "postgresql"), Allowed("org.checkerframework", "checker-qual"))
  )
  val hikari: Library = Library(
    "hikari",
    Seq("com.zaxxer" % "HikariCP" % Versions.hikari),
    Seq(Allowed("com.zaxxer", "HikariCP"), Allowed("org.slf4j", "slf4j-api"))
  )
  val flyway: Library = Library(
    "flyway",
    Seq(
      "org.flywaydb" % "flyway-core" % Versions.flyway,
      "org.flywaydb" % "flyway-database-postgresql" % Versions.flyway
    ),
    Seq(
      Allowed("org.flywaydb", "flyway-.*"),
      Allowed("com.fasterxml.jackson.core", ".*"),
      Allowed("com.fasterxml.jackson.dataformat", ".*"),
      Allowed("com.fasterxml.jackson.datatype", ".*"),
      Allowed("com.google.code.gson", "gson")
    )
  )
  val sttpClient: Library = Library(
    "sttp-client4",
    Seq("com.softwaremill.sttp.client4" %% "core" % Versions.sttp),
    Seq(
      Allowed("com.softwaremill.sttp.client4", "core"),
      Allowed("com.softwaremill.sttp.model", ".*"),
      Allowed("com.softwaremill.sttp.shared", ".*")
    )
  )
  val sconfig: Library = Library(
    "sconfig",
    Seq("org.ekrich" %% "sconfig" % Versions.sconfig),
    Seq(Allowed("org.ekrich", "sconfig"), Allowed("org.scala-lang.modules", "scala-collection-compat"))
  )
  val configDerivation: Library = kubuszok("kindlings-sconfig-derivation")
  val chimney: Library = Library(
    "chimney",
    Seq("io.scalaland" %% "chimney" % Versions.chimney),
    Seq(Allowed("io.scalaland", "chimney.*"))
  )
  val chimneyForMacros: Library =
    chimney.copy(name = "chimney (provided)", modules = Seq("io.scalaland" %% "chimney" % Versions.chimney % Provided))
  val scallop: Library = Library(
    "scallop",
    Seq("org.rogach" %% "scallop" % Versions.scallop),
    Seq(Allowed("org.rogach", "scallop"))
  )
  val laminar: Library = Library(
    "laminar",
    Seq("com.raquo" %% "laminar" % Versions.laminar),
    Seq(Allowed("com.raquo", ".*"), Allowed("org.scala-js", "scalajs-dom"), Allowed("app.tulz", "tuplez-.*"))
  )
  val scalaJsDom: Library = Library(
    "scalajs-dom",
    Seq("org.scala-js" %% "scalajs-dom" % Versions.scalaJsDom),
    Seq(Allowed("org.scala-js", "scalajs-dom"))
  )
  val tapirServer: Library = Library(
    "tapir-netty-server-sync",
    Seq(
      Seq(
        "netty-transport-native-kqueue",
        "netty-transport-native-epoll",
        "netty-transport-native-io_uring",
        "netty-resolver-dns-native-macos",
        "netty-codec-native-quic"
      ).foldLeft("com.softwaremill.sttp.tapir" %% "tapir-netty-server-sync" % Versions.tapir)(_.exclude("io.netty", _))
    ),
    Seq(
      Allowed("com.softwaremill.sttp.tapir", "tapir-.*"),
      Allowed("io.netty", ".*"),
      Allowed("org.playframework.netty", ".*"),
      Allowed("org.reactivestreams", ".*"),
      Allowed("com.softwaremill.ox", ".*"),
      Allowed("com.softwaremill.jox", ".*"),
      Allowed("org.slf4j", "slf4j-api")
    )
  )
  val chimp: Library = Library(
    "chimp",
    Seq(("com.softwaremill.chimp" %% "chimp-server" % Versions.chimp).exclude("io.circe", "circe-generic_3")),
    Seq(
      Allowed("com.softwaremill.chimp", ".*"),
      Allowed("com.softwaremill.sttp.apispec", ".*"),
      Allowed("org.apache.httpcomponents", "httpclient|httpcore|httpmime"),
      Allowed("commons-logging", "commons-logging"),
      Allowed("commons-codec", "commons-codec"),
      Allowed("com.softwaremill.common", "tagging"),
      Allowed("io.circe", "circe-core|circe-numbers|circe-parser|circe-jawn"),
      Allowed("org.typelevel", "jawn-parser|cats-core|cats-kernel")
    )
  )
  val scribe: Library = Library(
    "scribe",
    Seq("com.outr" %% "scribe" % Versions.scribe, "com.outr" %% "scribe-slf4j2" % Versions.scribe),
    Seq(
      Allowed("com.outr", "scribe.*|perfolation|moduload"),
      Allowed("com.lihaoyi", "sourcecode"),
      Allowed("org.slf4j", "slf4j-api")
    )
  )
  val flexmark: Library = Library(
    "flexmark",
    Seq(
      "com.vladsch.flexmark" % "flexmark" % Versions.flexmark,
      "com.vladsch.flexmark" % "flexmark-ext-tables" % Versions.flexmark
    ),
    Seq(Allowed("com.vladsch.flexmark", "flexmark.*"), Allowed("org.jetbrains", "annotations"))
  )
  val snakeyaml: Library = Library(
    "snakeyaml",
    Seq("org.yaml" % "snakeyaml" % Versions.snakeyaml),
    Seq(Allowed("org.yaml", "snakeyaml"))
  )
  val di: Library = kubuszok("kindlings-di")
  val openApiForTests: Library = Library(
    "tapir-openapi-docs + kindlings-tapir-openapi-jsoniter (test)",
    Seq(
      ("com.softwaremill.sttp.tapir" %% "tapir-openapi-docs" % Versions.tapir % Test)
        .exclude("com.softwaremill.quicklens", "quicklens_3"),
      ("com.kubuszok" %% "kindlings-tapir-openapi-jsoniter" % Versions.kindlings % Test)
        .exclude("com.softwaremill.sttp.tapir", "tapir-openapi-docs_3")
    ),
    Seq(
      Allowed("com.softwaremill.sttp.tapir", "tapir-openapi-docs|tapir-apispec-docs"),
      Allowed("com.softwaremill.sttp.apispec", "openapi-model|asyncapi-model|apispec-model"),
      Allowed("com.kubuszok", "kindlings-tapir-openapi-jsoniter|kindlings-jsoniter-json"),
      Allowed("com.kubuszok", "hearth.*"),
      Allowed("com.kubuszok", "kindlings-derivation-commons|kindlings-macro-commons")
    )
  )
  val apispecSchemes: Seq[Setting[?]] = Seq(
    Keys.libraryDependencySchemes ++= Seq("jsonschema-circe", "apispec-model", "openapi-model")
      .map(module => "com.softwaremill.sttp.apispec" %% module % VersionScheme.Always)
  )
  val coursierInterface: Library = Library(
    "coursier-interface",
    Seq("io.get-coursier" % "interface" % Versions.coursierInterface),
    Seq(Allowed("io.get-coursier", "interface"), Allowed("org.slf4j", "slf4j-api"))
  )
  val compiler: Library = Library(
    "scala3-compiler",
    Seq("org.scala-lang" %% "scala3-compiler" % Versions.scala % Provided),
    Seq(
      Allowed("org.scala-lang", "scala3-compiler|scala3-interfaces|tasty-core|scala3-library|scala-library"),
      Allowed("org.scala-lang.modules", "scala-asm"),
      Allowed("org.ow2.asm", "asm.*"),
      Allowed("org.scala-sbt", "compiler-interface|util-interface"),
      Allowed("org.jline", ".*"),
      Allowed("net.java.dev.jna", ".*")
    )
  )

  val compilerForTests: Library =
    compiler.copy(modules = Seq("org.scala-lang" %% "scala3-compiler" % Versions.scala % Test))

  val arch4sForTests: Library = Library(
    "arch4s (test)",
    Seq("arch4s-core", "arch4s-lang", "arch4s-library", "arch4s-importer")
      .map(module => "com.kubuszok" %% module % Versions.arch4s % Test) ++
      Seq(
        "org.scala-lang" %% "scala3-tasty-inspector" % Versions.scala % Test,
        "org.scala-lang" %% "scala3-compiler" % Versions.scala % Test
      ),
    Seq(
      Allowed("com.kubuszok", "arch4s-core|arch4s-lang|arch4s-library|arch4s-importer"),
      Allowed("org.scala-lang", "scala3-tasty-inspector")
    ) ++ compiler.allowed
  )

  val tests: Library = Library(
    "test",
    Seq(
      "org.scalameta" %% "munit" % Versions.munit % Test,
      "org.scalacheck" %% "scalacheck" % Versions.scalacheck % Test,
      "com.kubuszok" %% "kindlings-scalacheck-derivation" % Versions.kindlings % Test,
      "com.kubuszok" %% "kindlings-diff-derivation" % Versions.kindlings % Test,
      "com.kubuszok" %% "kindlings-fast-show-pretty" % Versions.kindlings % Test
    ),
    Seq(
      Allowed("org.scalameta", "munit.*|junit-interface"),
      Allowed("org.portable-scala", "portable-scala-reflect"),
      Allowed("junit", "junit"),
      Allowed("org.hamcrest", "hamcrest-core"),
      Allowed("org.scalacheck", "scalacheck"),
      Allowed("org.scala-sbt", "test-interface"),
      Allowed("org.scala-js", "scalajs-test-.*|scalajs-junit-test-runtime"),
      Allowed(
        "com.kubuszok",
        "kindlings-scalacheck-derivation|kindlings-diff-derivation|kindlings-fast-show-pretty|kindlings-derivation-commons|hearth.*"
      )
    )
  )
}
