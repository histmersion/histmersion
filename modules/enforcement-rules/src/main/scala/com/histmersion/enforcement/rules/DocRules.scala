package com.histmersion.enforcement.rules

import java.util.Locale

object DocRules:
  private val excuses = List(
    "workaround",
    "hack",
    "for now",
    "temporary",
    "todo",
    "fixme",
    "xxx",
    "until ",
    "legacy",
    "kept for",
    "compiled before",
    "still compiles",
    "should be"
  )
  private val stopWords = Set(
    "the",
    "and",
    "for",
    "with",
    "this",
    "that",
    "from",
    "into",
    "are",
    "its",
    "was",
    "has",
    "have",
    "been",
    "which",
    "when",
    "then",
    "than",
    "not",
    "but",
    "all",
    "any",
    "one",
    "each",
    "per",
    "given",
    "returns",
    "return"
  )
  private val word = """[A-Za-z][A-Za-z0-9]*""".r
  private val param = """@(?:param|tparam)\s+(\w+)\s*(.*)""".r

  def problems(doc: String, following: String): List[String] =
    val lower = doc.toLowerCase(Locale.ROOT)
    val excuse =
      excuses.find(lower.contains).map(found => s"the Scaladoc names an excuse (\"${found.trim}\"): open an issue")
    val lines = body(doc)
    val repeated = lines.collect {
      case param(name, rest) if words(rest).toSet.subsetOf(split(name).toSet) =>
        s"@param $name only repeats its name: say what the signature cannot, or drop the tag"
    }
    val prose = lines.filterNot(_.startsWith("@")).flatMap(words).filterNot(stopWords.contains)
    val signature = words(signatureText(following)).toSet
    val restated = Option.when(prose.nonEmpty && prose.count(signature.contains) * 5 >= prose.size * 4)(
      "the Scaladoc restates the signature: say what it cannot (units, ranges, errors, lifecycle)"
    )
    excuse.toList ++ repeated ++ restated.toList

  private def body(doc: String): List[String] =
    doc
      .stripPrefix("/**")
      .stripSuffix("*/")
      .linesIterator
      .map(_.trim.stripPrefix("*").trim)
      .filter(_.nonEmpty)
      .toList

  private def signatureText(following: String): String =
    following.takeWhile(c => c != '=' && c != '{').take(400)

  private def words(text: String): List[String] =
    word.findAllIn(text).toList.flatMap(split).filter(_.length >= 3)

  private def split(identifier: String): List[String] =
    identifier
      .split("(?<=[a-z0-9])(?=[A-Z])|_")
      .toList
      .map(_.toLowerCase(Locale.ROOT))
      .filter(_.nonEmpty)
