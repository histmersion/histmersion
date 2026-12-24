package com.histmersion
package api.media.imports

import api.kernel.Markdown
import api.kernel.contribution.PluginStanding
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object MediaImport:
  final case class Request(
      provider: Option[Provider],
      dryRun: Option[DryRun],
      limit: Option[Limit],
      place: Option[Target],
      event: Option[Target],
      refresh: Option[Refresh]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class ProviderInfo(
      name: Provider,
      title: Text,
      over: Text,
      description: Text,
      plugin: Text,
      builtin: Flag,
      licences: Text,
      checked: Checked,
      standing: PluginStanding
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  type Checked = Checked.T
  object Checked extends Newtype[Long, Pure]

  final case class Report(
      provider: Provider,
      dryRun: DryRun,
      targets: Count,
      items: Count,
      statements: Count,
      files: Count,
      byLicence: Vector[Tally],
      byRole: Vector[Tally],
      rejected: Vector[Tally],
      stored: Count,
      updated: Count,
      linked: Count,
      categories: Count,
      revoked: Vector[Text],
      failed: Vector[Text],
      pending: Count,
      batches: Count,
      samples: Vector[Sample]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Tally(key: Text, n: Count, allowed: Flag) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Sample(
      targetType: Text,
      targetId: Target,
      targetLabel: Text,
      key: Text,
      title: Text,
      license: Text,
      basis: Text,
      url: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]:
    private[imports] def title(provider: Provider): String = unwrap(provider) match
      case "wikimedia-commons"         => "Wikimedia Commons"
      case "wikimedia-commons-depicts" => "Wikimedia Commons (depictions)"
      case "met-museum"                => "The Metropolitan Museum of Art"
      case "cleveland-museum"          => "The Cleveland Museum of Art"
      case "art-institute-chicago"     => "The Art Institute of Chicago"
      case "library-of-congress"       => "Library of Congress"
      case "pleiades"                  => "Pleiades (linked Commons files)"
      case "open-context"              => "Open Context"
      case "smithsonian"               => "Smithsonian Institution"
      case "europeana"                 => "Europeana"
      case other                       => other

    private[imports] def nouns(provider: Provider): (String, String, String, String) = unwrap(provider) match
      case "met-museum" | "cleveland-museum" | "art-institute-chicago" | "library-of-congress" | "open-context" |
          "smithsonian" | "europeana" =>
        ("place", "record", "match", "picture")
      case "pleiades" => ("place", "Pleiades record", "linked Commons file", "file")
      case _          => ("place/event", "Wikidata item", "picture statement", "file")

  type DryRun = DryRun.T
  object DryRun extends Newtype[Boolean, Pure]:
    private[imports] def preview(value: DryRun): Boolean = unwrap(value)

  type Refresh = Refresh.T
  object Refresh extends Newtype[Boolean, Pure]

  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]:
    private[imports] def enabled(value: Flag): Boolean = unwrap(value)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Target = Target.T
  object Target extends Newtype[String, Pure]:
    def nonblank(value: Target): Option[Target] = Option.when(unwrap(value).trim.nonEmpty)(carry(unwrap(value).trim))

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.size)
    private[imports] def number(value: Count): Int = unwrap(value)
    private[imports] def noun(value: Count, one: String, many: String): String =
      if unwrap(value) == 1 then one else many
    private[imports] def counted(value: Count, one: String, many: String): String =
      s"${unwrap(value).toString} ${noun(value, one = one, many = many)}"

  def markdown(report: Report): Markdown =
    val preview = DryRun.preview(report.dryRun)
    val nouns = Provider.nouns(report.provider)
    def counted(value: Count, one: String): String =
      Count.counted(
        value,
        one = one,
        many = one match
          case "place/event" => "places/events"
          case "match"       => "matches"
          case other         => other + "s"
      )
    val mode = if preview then "dry run — nothing stored" else "stored"
    val records =
      counted(report.items, nouns._2) + (if nouns._2 == "record" || nouns._2 == "Pleiades record" then " read" else "")
    val licences = if report.byLicence.isEmpty then "_none_"
    else
      report.byLicence
        .map(tally =>
          s"| `${tally.key.shown}` | ${tally.n.shown} | ${if Flag.enabled(tally.allowed) then "yes" else "**no**"} |"
        )
        .mkString("| licence | files | allowed |\n|---|---|---|\n", "\n", "")
    val samples = if report.samples.isEmpty then ""
    else
      s"\n\n**${if preview then "Would link" else "Linked"} (sample of ${report.samples.size.toString})**\n" + report.samples
        .map(sample =>
          s"- ${sample.targetType.shown} `${sample.targetId.shown}` (${sample.targetLabel.shown}) ← ${sample.title.shown} [`${sample.key.shown}`](${sample.url.shown}) · `${sample.license.shown}` — ${sample.basis.shown}"
        )
        .mkString("\n")
    val stored = if preview then ""
    else
      s"\n\n**Stored:** ${report.stored.shown} new · ${report.updated.shown} refreshed · ${report.linked.shown} link(s) · ${report.categories.shown} Commons ${Count.noun(report.categories, one = "category", many = "categories")}"
    val batches = if Count.number(report.batches) == 0 then ""
    else s" · ${Count.counted(report.batches, one = "batch", many = "batches")} run"
    val roles = if report.byRole.isEmpty then "none"
    else report.byRole.map(tally => s"${tally.key.shown} ${tally.n.shown}").mkString(" · ")
    val rejected = if report.rejected.isEmpty then ""
    else "\n\n**Not stored**\n" + report.rejected.map(tally => s"- ${tally.key.shown}: ${tally.n.shown}").mkString("\n")
    val revoked = if report.revoked.isEmpty then ""
    else
      "\n\n**Licence no longer allowed (kept — review):**\n" + report.revoked
        .map(note => s"- ${note.shown}")
        .mkString("\n")
    val failed = if report.failed.isEmpty then ""
    else "\n\n**Failed**\n" + report.failed.map(note => s"- ${note.shown}").mkString("\n")
    Markdown.lines(
      Vector(
        s"# Media import · ${Provider.title(report.provider)} ($mode)",
        "",
        s"**Asked about:** ${counted(report.targets, nouns._1)} · $records · ${counted(report.statements, nouns._3)} · ${counted(report.files, nouns._4)}  ",
        s"**By provider:** ${Provider.title(report.provider)} ${report.files.shown}  ",
        s"**By role:** $roles",
        "",
        licences + rejected + samples + stored + revoked + failed + s"\n\n**Not asked yet:** ${Count.counted(report.pending, one = "place/event", many = "places/events")}$batches"
      )
    )

  def providersMarkdown(providers: Vector[ProviderInfo]): Markdown =
    Markdown.lines(
      providers.map(provider =>
        s"${provider.name.shown}${provider.standing.note}: ${provider.title.shown} (${provider.over.shown}) — " +
          s"${provider.description.shown} · ${provider.checked.shown} subject(s) asked"
      )
    )
