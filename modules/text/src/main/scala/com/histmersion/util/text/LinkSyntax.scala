package com.histmersion
package util.text

import io.github.iltotore.iron.RefinedType
import io.github.iltotore.iron.constraint.any.Pure

object LinkSyntax:
  type Target = Target.T
  object Target extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Target = Target(s"$wire")

    private[text] def normalized(raw: String): Option[Target] =
      val t = raw.takeWhile(_ != '|').takeWhile(_ != '#').trim.toLowerCase
      if t.isEmpty || !SlugShape.matches(t) then None else Some(Target(t))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Text = Text(s"$wire")

    extension (text: Text)
      def target: Option[Target] = Target.normalized(text.value)

      def targets: List[Target] =
        Link
          .findAllMatchIn(text.value)
          .filter(_.group(1).isEmpty)
          .flatMap(m => Target.normalized(m.group(2)))
          .toList
          .distinct

  val Link: scala.util.matching.Regex = """(!?)\\?\[\\?\[([^\[\]\n]+?)\\?\]\\?\]""".r

  private val SlugShape = """^[a-z0-9][a-z0-9_.-]*$""".r

  private val CitekeyShape = """^(?=.*(?:_|\d{4}))[a-z][a-z0-9_]*$""".r

  def isCitekeyShaped(s: String): Boolean = CitekeyShape.matches(s)

  def pairKeys(text: String): Option[(String, String)] =
    def key(s: String) = s.trim.stripPrefix("[[").stripSuffix("]]").trim.map(_.toLower)
    text.replace("->", ">").replace("→", ">").split(">", -1).toList match
      case a :: b :: Nil if key(a).nonEmpty && key(b).nonEmpty && key(a) != key(b) => Some((key(a), key(b)))
      case _                                                                       => None
