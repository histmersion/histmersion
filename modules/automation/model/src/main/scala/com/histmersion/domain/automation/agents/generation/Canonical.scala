package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, ToolName}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.regex.Matcher

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.util.matching.Regex

final case class Canonical(definitions: Vector[Definition], fragments: Vector[Fragment], skills: Vector[Skill]):
  def system(definition: Definition, style: ToolStyle): Either[Problems, Canonical.Prompt] =
    val keep = Canonical.headless(definition)
    val included = definition.include.map { include =>
      val read = if include == Fragment.Name.writingRules then Fragment.Name.writingGuide else include
      fragments
        .find(_.name == read)
        .toRight(Definition.Refused(definition.file, Definition.Flaw.IncludeMissing(include)))
        .map { fragment =>
          val text = Canonical.forAudience(fragment.body.text, keep).trim
          if include == Fragment.Name.writingGuide then s"${Canonical.guideHeading}\n\n$text"
          else if include == Fragment.Name.writingRules then s"${Canonical.rulesHeading}\n\n$text"
          else text
        }
    }
    val inlined = definition.skills.map { name =>
      skills
        .find(_.name == name)
        .toRight(Definition.Refused(definition.file, Definition.Flaw.SkillMissing(name)))
        .map(skill => s"# Skill: ${skill.name.text}\n\n${Canonical.forAudience(skill.body.text, keep).trim}")
    }
    val parts = included ++ inlined
    NonEmptyVector.from(parts.collect { case Left(refused) => refused }) match
      case Some(problems) => Left(problems)
      case None           =>
        val body = Canonical.forAudience(definition.body.text, keep).trim
        Right(
          Canonical.Prompt.of(
            Canonical.rendered((body +: parts.collect { case Right(part) => part }).mkString("\n\n"), style)
          )
        )

  def refusals(known: Set[ToolName]): Vector[Definition.Refused] =
    val names = known.map(_.text)
    val markers =
      (definitions.map(definition => definition.file -> definition.body.text) ++
        fragments.sortBy(_.name.text).map(fragment => fragment.file -> fragment.body.text))
        .flatMap((file, text) => Canonical.markerFlaws(text).map(Definition.Refused(file, _)))
    val perDefinition = definitions.flatMap { definition =>
      val prompt = system(definition, ToolStyle.Bare).left.toOption.toVector.flatMap(_.toVector).collect {
        case refused: Definition.Refused => refused
      }
      val named = Canonical.placeholders(definition.body.text) ++ definition.include.flatMap(include =>
        fragments.find(_.name == include).toVector.flatMap(fragment => Canonical.placeholders(fragment.body.text))
      )
      prompt ++ named
        .filterNot(names)
        .map(tool => Definition.Refused(definition.file, Definition.Flaw.ToolUnknown(tool)))
    }
    val perSkill = skills.sortBy(_.name.text).flatMap { skill =>
      Canonical
        .placeholders(s"${skill.headerText}\n${skill.body.text}")
        .filterNot(names)
        .map(tool => Definition.Refused(skill.file, Definition.Flaw.ToolUnknown(tool))) ++
        Option
          .when(skill.description.length > Canonical.descriptionLimit)(
            Definition.Refused(skill.file, Definition.Flaw.DescriptionLong)
          )
          .toVector
    }
    markers ++ perDefinition ++ perSkill

  def known(offered: Vector[ToolName]): Vector[ToolName] =
    val texts = definitions.map(_.body.text) ++ fragments.map(_.body.text) ++
      skills.map(skill => skill.headerText + skill.body.text)
    (texts.flatMap(Canonical.placeholders) ++ offered.map(_.text)).distinct.sorted.map(ToolName.written)

  def fingerprint: Canonical.Hash =
    val parts =
      definitions
        .sortBy(definition => AgentDefinition.Name.text(definition.name))
        .map(definition =>
          s"${AgentDefinition.Name.text(definition.name)}\u0000${definition.body.text}\u0000${definition.fingerprint.text}"
        ) ++
        fragments.sortBy(_.name.text).map(fragment => s"${fragment.name.text}\u0000${fragment.body.text}") ++
        skills
          .sortBy(_.name.text)
          .map(skill => s"${skill.name.text}\u0000${skill.headerText}\u0000${skill.body.text}")
    Canonical.Hash.of(parts.mkString("\u0001"))

object Canonical:
  trait Source extends SharedCapability:
    def read: Either[Problems, Canonical]

  object Source:
    def fixed(value: Canonical): Source = new Source:
      def read: Either[Problems, Canonical] = Right(value)

  type Directory = Directory.T
  object Directory extends Newtype[String, Pure]:
    def specified(value: Directory): Option[Directory] =
      val trimmed = unwrap(value).trim
      Option.when(trimmed.nonEmpty)(carry(trimmed))

  type Prompt = Prompt.T
  object Prompt extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Prompt = carry(raw)
    extension (prompt: Prompt) private[generation] def text: String = unwrap(prompt)

  type Hash = Hash.T
  object Hash extends Newtype[String, Pure]:
    private[generation] def of(text: String): Hash =
      carry(
        MessageDigest
          .getInstance("SHA-256")
          .digest(text.getBytes(StandardCharsets.UTF_8))
          .map(byte => f"${byte & 0xff}%02x")
          .mkString
      )
    extension (hash: Hash) private[generation] def text: String = unwrap(hash)

  private def guideHeading = "# The writing guide (docs/writing-guide.md)"
  private def rulesHeading = "# The writing guide (docs/writing-guide.md): the rules an article is held to"
  private def descriptionLimit = 1024
  private def marked = """(?s)<!-- only:([a-z]+) -->\n?(.*?)<!-- /only:\1 -->\n?""".r
  private def marker = """<!-- (/?)only:([a-z]+) -->""".r
  private def placeholder = """\{\{tool:([a-z_]+|\*)\}\}""".r

  private[generation] def headless(definition: Definition): Set[Audience] =
    if definition.include.contains(Fragment.Name.writingGuide) then Set(Audience.Headless, Audience.Writer)
    else Set(Audience.Headless)

  private[generation] def forAudience(text: String, keep: Set[Audience]): String =
    if !text.contains("<!-- only:") then text
    else
      marked
        .replaceAllIn(
          text,
          found =>
            val kept = group(found, 1).flatMap(Audience.marked).exists(keep.contains)
            Matcher.quoteReplacement(group(found, 2).filter(_ => kept).mkString)
        )
        .replaceAll("\n{3,}", "\n\n")

  private[generation] def rendered(text: String, style: ToolStyle): String =
    placeholder.replaceAllIn(
      text,
      found =>
        Matcher.quoteReplacement(group(found, 1) match
          case Some("*") if style == ToolStyle.Bare => "the histmersion tools"
          case Some(tool)                           => style.tool(tool)
          case None                                 => found.matched)
    )

  private[generation] def placeholders(text: String): Vector[String] =
    placeholder.findAllMatchIn(text).flatMap(group(_, 1)).filter(_ != "*").toVector.distinct

  private def group(found: Regex.Match, at: Int): Option[String] = Option(found.group(at))

  private[generation] def markerFlaws(text: String): Vector[Definition.Flaw] =
    val found = marker
      .findAllMatchIn(text)
      .flatMap(found => group(found, 2).map(audience => (group(found, 1).contains("/"), audience)))
      .toVector
    val unknown = found
      .map(_._2)
      .distinct
      .filter(Audience.marked(_).isEmpty)
      .map(Definition.Flaw.AudienceUnknown(_))
    @tailrec def paired(
        rest: List[(Boolean, String)],
        open: Option[String],
        flaws: Vector[Definition.Flaw]
    ): Vector[Definition.Flaw] =
      (open, rest) match
        case (_, Nil)                          => flaws ++ open.map(Definition.Flaw.MarkerUnclosed(_))
        case (None, (false, audience) :: tail) => paired(tail, Some(audience), flaws)
        case (Some(opened), (true, audience) :: tail) if opened == audience => paired(tail, None, flaws)
        case (Some(opened), (false, audience) :: tail)                      =>
          paired(tail, Some(audience), flaws :+ Definition.Flaw.MarkerNested(audience = audience, open = opened))
        case (opened, (true, audience) :: tail) =>
          paired(tail, opened, flaws :+ Definition.Flaw.MarkerUnopened(audience))
    unknown ++ paired(found.toList, None, Vector.empty)
