package com.histmersion
package testsupport

object TypeNamesShown:

  val ProperNames: Set[String] =
    Set(
      "GeoJSON",
      "YubiKey",
      "YubiKeys",
      "KeePassXC",
      "ChatGPT",
      "OpenAlex",
      "PostgreSQL",
      "CrossRef",
      "PeriodO",
      "WebP",
      "FeatureCollection",
      "GeoTIFF",
      "BigTIFF",
      "KiB",
      "MiB"
    )

  private val Dotted = """\b[A-Za-z][A-Za-z0-9]*(\.[A-Z][A-Za-z0-9]*)+\b""".r
  private val Camel = """\b[A-Z][a-z]+[A-Z][A-Za-z]*\b""".r

  def in(sentence: String): Option[String] =
    val own = sentence
      .replaceAll("^Invalid arguments: DecodingFailure at ", "Invalid arguments at ")
      .split(" — ")
      .head
      .replaceAll("'[^']*'", "''")
      .replaceAll("\"[^\"]*\"", "\"\"")
      .replaceAll("`[^`]*`", "``")
      .replaceAll("META-INF/\\S*", "")
      .replaceAll("\\b[a-z][\\w.]*\\.[A-Z]\\w*(Exception|Error)\\b", "")
    Dotted.findFirstIn(own).orElse(Camel.findAllIn(own).find(w => !ProperNames(w)))

  def sentencesOf(transcript: String): Vector[String] =
    """"(?:message|text)"\s*:\s*"((?:[^"\\]|\\.)*)"""".r
      .findAllMatchIn(transcript)
      .map(_.group(1).replace("\\\"", "\"").replace("\\n", "\n"))
      .toVector
