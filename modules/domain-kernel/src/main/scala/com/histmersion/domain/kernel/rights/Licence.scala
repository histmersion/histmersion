package com.histmersion
package domain.kernel.rights

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class Licence private (id: Option[Licence.Id], family: Licence.Family) derives CanEqual

object Licence:
  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[rights] def of(text: String): Option[Id] = Option.when(text.nonEmpty)(carry(text))

  type Statement = Statement.T
  object Statement extends Newtype[String, Pure]:
    def from(text: String): Statement = carry(text)
    def inherited(statement: Statement): Option[Statement] =
      val trimmed = unwrap(statement).replaceAll("^ +| +$", "")
      Option.when(trimmed.nonEmpty)(carry(trimmed))
    private[rights] def text(value: Statement): String = unwrap(value)

  type Url = Url.T
  object Url extends Newtype[String, Pure]:
    def from(text: String): Option[Url] = Option.when(text.trim.nonEmpty)(carry(text.trim))
    private[rights] def text(value: Url): String = unwrap(value)

  type AllowList = AllowList.T
  object AllowList extends Newtype[String, Pure]:
    def from(csv: String): AllowList = carry(csv)

    def families(csv: AllowList): Set[Family] =
      unwrap(csv)
        .split(",")
        .iterator
        .flatMap(s => Family.named(s.trim.toLowerCase(Locale.ROOT)))
        .filterNot(_.never)
        .toSet

  enum Family derives CanEqual:
    case Cc0, PublicDomain, CcBy, CcBySa, CcByNc, CcByNcSa, CcByNd, CcByNcNd, Gfdl, AllRightsReserved, Unknown

    def needsAttribution: Boolean = this match
      case CcBy | CcBySa | CcByNc | CcByNcSa | CcByNd | CcByNcNd | Gfdl => true
      case Cc0 | PublicDomain | AllRightsReserved | Unknown             => false

    def isPublicDomain: Boolean = this == Cc0 || this == PublicDomain
    def never: Boolean = this == AllRightsReserved || this == Unknown

  object Family:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[rights] def of(text: String): Wire = carry(text)
      private[rights] def text(value: Wire): String = unwrap(value)

    def wire(value: Family): Wire = Wire.of(value match
      case Family.Cc0               => "cc0"
      case Family.PublicDomain      => "public-domain"
      case Family.CcBy              => "cc-by"
      case Family.CcBySa            => "cc-by-sa"
      case Family.CcByNc            => "cc-by-nc"
      case Family.CcByNcSa          => "cc-by-nc-sa"
      case Family.CcByNd            => "cc-by-nd"
      case Family.CcByNcNd          => "cc-by-nc-nd"
      case Family.Gfdl              => "gfdl"
      case Family.AllRightsReserved => "all-rights-reserved"
      case Family.Unknown           => "unknown")

    private[rights] def named(text: String): Option[Family] = values.find(f => Wire.text(wire(f)) == text)
    def from(wire: Wire): Option[Family] = named(Wire.text(wire))
    def allowable: Vector[Family] = values.toVector.filterNot(_.never)

  private def named(id: String, family: Family): Licence = new Licence(Id.of(id), family)
  private def ccName = "^cc-by(-nc)?(-sa|-nd)?(?:-([0-9](?:\\.[0-9])?))?(?:-([a-z]{2,3}))?$".r
  private def ccUrl =
    "^https?://(?:www\\.)?creativecommons\\.org/licenses/([a-z-]+)/([0-9](?:\\.[0-9])?)(?:/([a-z]{2,3}))?/?(?:deed\\.[a-z-]+)?$".r
  private def pdUrl =
    "^https?://(?:www\\.)?creativecommons\\.org/publicdomain/(zero|mark)/[0-9.]+/?(?:deed\\.[a-z-]+)?$".r

  def unknown(statement: Statement): Licence = named(Statement.text(statement), Family.Unknown)

  def classify(statement: Statement): Licence =
    val text = Statement.text(statement).trim.toLowerCase(Locale.ROOT).replaceAll("[\\s_]+", "-")
    text match
      case ccName(nc, variant, version, port) =>
        val family = (List("cc-by") ++ Option(nc).toList ++ Option(variant).toList).mkString
        val number = Option(version).map(v => if v.contains(".") then v else v + ".0")
        val parts = List(Some(family.toUpperCase(Locale.ROOT)), number, Option(port).map(_.toUpperCase(Locale.ROOT)))
        named(parts.flatten.mkString("-"), Family.named(family).getOrElse(Family.Unknown))
      case public
          if public == "pd" || public.startsWith("pd-") || public.startsWith(
            "public-domain"
          ) || public == "publicdomain" || public.startsWith("pdm") =>
        named("public-domain", Family.PublicDomain)
      case zero if zero.startsWith("cc0") || zero == "cc-zero" || zero == "cc-0" => named("CC0-1.0", Family.Cc0)
      case gfdl if gfdl.startsWith("gfdl")                                       => named("GFDL", Family.Gfdl)
      case reserved
          if reserved == "arr" || reserved == "all-rights-reserved" || reserved == "copyrighted" || reserved.startsWith(
            "©"
          ) =>
        named("all-rights-reserved", Family.AllRightsReserved)
      case other => named(other, Family.Unknown)

  def ofUrl(url: Url): Licence =
    val text = Url.text(url).trim.toLowerCase(Locale.ROOT)
    text match
      case pdUrl(kind) if Option(kind).contains("zero") => named("CC0-1.0", Family.Cc0)
      case pdUrl(_)                                     => named("public-domain", Family.PublicDomain)
      case ccUrl(code, version, port)                   =>
        classify(Statement.from("cc-" + code + "-" + version + Option(port).fold("")("-" + _)))
      case other => named(other, Family.Unknown)

  def ofStatement(statement: Statement): Licence =
    val text = Statement.text(statement)
    if text.toLowerCase(Locale.ROOT).matches("^https?://.*") then Url.from(text).fold(unknown(statement))(ofUrl)
    else classify(statement)

  def firstKnown(statements: List[Statement]): Licence =
    val candidates = statements.map(s => Statement.text(s).trim).filter(_.nonEmpty)
    candidates.iterator
      .map(s => classify(Statement.from(s)))
      .find(_.family != Family.Unknown)
      .getOrElse(candidates.headOption.fold(new Licence(None, Family.Unknown))(s => unknown(Statement.from(s))))

  def parse(machine: Option[Statement], short: Option[Statement]): Licence = firstKnown(machine.toList ++ short.toList)

  def allowed(licence: Licence, families: Set[Family]): Boolean = !licence.family.never && families(licence.family)
