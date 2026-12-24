package com.histmersion
package domain.media.imports

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import domain.kernel.rights.Licence
import domain.media.assets.Asset
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class ImportProvider(name: ImportProvider.Name, check: Asset.Provider, stored: Asset.Provider)

object ImportProvider:
  final case class Info(
      provider: ImportProvider,
      title: Text,
      description: Text,
      plugin: Text,
      subjects: Subjects,
      origin: Origin,
      licences: Licence.AllowList
  )
  final case class Resolved(info: Info, selection: ImportTarget.Selection, rule: MediaImporter.Rule)
  final case class Listed(name: Name, info: Option[Info], checked: ImportCheck.Targets)

  def listed(registered: Vector[Info], checked: Vector[(Asset.Provider, ImportCheck.Targets)]): Vector[Listed] =
    def total(found: Vector[(Asset.Provider, ImportCheck.Targets)]): ImportCheck.Targets =
      ImportCheck.Targets.counted(found.map((_, n) => ImportCheck.Targets.rawOf(n)).sum)
    val known =
      registered.map(info => Listed(info.provider.name, Some(info), total(checked.filter(_._1 == info.provider.check))))
    val unserved = checked
      .filterNot((provider, _) => registered.exists(_.provider.check == provider))
      .map((provider, n) => (Name.canonical(Name.lift.carried(provider)), n))
    val gone = unserved
      .map(_._1)
      .distinct
      .sortWith((a, b) => Name.precedes(left = a, right = b))
      .map(name =>
        Listed(
          name,
          None,
          ImportCheck.Targets
            .counted(unserved.filter(_._1 == name).map(found => ImportCheck.Targets.rawOf(found._2)).sum)
        )
      )
    known ++ gone

  enum Subjects derives CanEqual:
    case Places, Events, Both

  enum Origin derives CanEqual:
    case Builtin, Plugin

  enum Problem extends KernelProblem derives CanEqual:
    case Unavailable(provider: Name)
    case Unknown(provider: Name, available: Vector[Name])
    def outcome: Outcome = Outcome.Usage

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  def origin(name: Name): Origin =
    if builtins.exists(_.name == Name.canonical(name)) then Origin.Builtin else Origin.Plugin

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[imports] def precedes(left: Name, right: Name): Boolean =
      val a = unwrap(left).codePoints().toArray
      val b = unwrap(right).codePoints().toArray
      a.iterator.zip(b.iterator).find((x, y) => x != y).fold(a.length < b.length)((x, y) => x < y)

    def canonical(asked: Name): Name =
      val text = unwrap(asked).trim.toLowerCase(Locale.ROOT)
      carry(text match
        case "" | "commons" | "wikimedia-commons"       => "wikidata"
        case "depictions" | "wikimedia-commons-depicts" => "depicts"
        case "met-museum"                               => "met"
        case "cma" | "cleveland-museum"                 => "cleveland"
        case "artic" | "art-institute-chicago"          => "aic"
        case "library-of-congress"                      => "loc"
        case "open-context" | "oc"                      => "opencontext"
        case "si" | "smithsonian-open-access"           => "smithsonian"
        case other                                      => other)

  def of(asked: Name): ImportProvider =
    val name = Name.canonical(asked)
    builtins.find(_.name == name).getOrElse {
      val provider = Asset.Provider.lift.carried(name)
      ImportProvider(name, check = provider, stored = provider)
    }

  def ordered(names: Vector[Name]): Vector[ImportProvider] =
    val registered = names.map(of).distinct
    val own = builtins.filter(entry => registered.exists(_.name == entry.name))
    own ++ registered
      .filterNot(entry => builtins.exists(_.name == entry.name))
      .sortWith((a, b) => Name.precedes(left = a.name, right = b.name))

  def known(names: Vector[Name]): Vector[ImportProvider] = ordered(builtins.map(_.name) ++ names)

  private def builtins: Vector[ImportProvider] = Vector(
    ImportProvider(Name("wikidata"), Asset.Provider("wikimedia-commons"), Asset.Provider("wikimedia-commons")),
    ImportProvider(Name("depicts"), Asset.Provider("wikimedia-commons-depicts"), Asset.Provider("wikimedia-commons")),
    ImportProvider(Name("met"), Asset.Provider("met-museum"), Asset.Provider("met-museum")),
    ImportProvider(Name("cleveland"), Asset.Provider("cleveland-museum"), Asset.Provider("cleveland-museum")),
    ImportProvider(Name("aic"), Asset.Provider("art-institute-chicago"), Asset.Provider("art-institute-chicago")),
    ImportProvider(Name("loc"), Asset.Provider("library-of-congress"), Asset.Provider("library-of-congress")),
    ImportProvider(Name("pleiades"), Asset.Provider("pleiades"), Asset.Provider("wikimedia-commons")),
    ImportProvider(Name("opencontext"), Asset.Provider("open-context"), Asset.Provider("open-context")),
    ImportProvider(Name("smithsonian"), Asset.Provider("smithsonian"), Asset.Provider("smithsonian")),
    ImportProvider(Name("europeana"), Asset.Provider("europeana"), Asset.Provider("europeana"))
  )
