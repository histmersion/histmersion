package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.Geocode
import domain.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object PlaceReview:
  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]:
    private[places] def lifted(raw: String): Rationale = carry(raw)
    private[places] def rawOf(value: Rationale): String = unwrap(value)

  type FeatureType = FeatureType.T
  object FeatureType extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): FeatureType = carry(raw)
    private[places] def rawOf(value: FeatureType): String = unwrap(value)
    private[places] def normalised(value: FeatureType): FeatureType = carry(unwrap(value).trim.toLowerCase(Locale.ROOT))

  type TimePeriod = TimePeriod.T
  object TimePeriod extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): TimePeriod = carry(raw)
    private[places] def rawOf(value: TimePeriod): String = unwrap(value)

  type Description = Description.T
  object Description extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Description = carry(raw)
    private[places] def rawOf(value: Description): String = unwrap(value)

  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    private[catalogue] def rawOf(value: Line): String = unwrap(value)
    private[places] def lifted(raw: String): Line = carry(raw)

  def polityTypes: Set[FeatureType] =
    Set("province", "province-2", "satrapy", "regio-augusti", "state", "diocese").map(FeatureType.lifted)

  def peopleTypes: Set[FeatureType] = Set(FeatureType.lifted("people"))

  def siteTypes: Set[FeatureType] = Set("settlement", "settlement-modern", "deme-attic").map(FeatureType.lifted)

  def wikidataClasses: Map[LinkedItem.ItemClass, LinkedItem.ClassLabel] = Map(
    LinkedItem.ItemClass.lifted("Q3024240") -> LinkedItem.ClassLabel.lifted("historical country"),
    LinkedItem.ItemClass.lifted("Q1620908") -> LinkedItem.ClassLabel.lifted("historical region"),
    LinkedItem.ItemClass.lifted("Q486972") -> LinkedItem.ClassLabel.lifted("human settlement"),
    LinkedItem.ItemClass.lifted("Q15661340") -> LinkedItem.ClassLabel.lifted("ancient city"),
    LinkedItem.ItemClass.lifted("Q839954") -> LinkedItem.ClassLabel.lifted("archaeological site")
  )

  def wikidataPolity: LinkedItem.ItemClass = LinkedItem.ItemClass.lifted("Q3024240")

  private def withdrawn = "(?i)^withdrawn\\b.*".r
  private def regionAside = "(?i).*\\([^)]*\\bregion\\b[^)]*\\).*".r
  private def withdrawnDuplicate = "(?i)^withdrawn\\s*\\(?duplicate\\)?\\s*:\\s*(.+)$".r

  private def yearText(year: Year): String =
    val raw = year.rawValue
    if raw < 0 then s"${-raw} BCE" else if raw == 0 then "1 BCE" else s"$raw CE"

  private[catalogue] def periodText(period: Place.Period): String = (period.start, period.end) match
    case (Some(a), Some(b)) => if a == b then yearText(a) else s"${yearText(a)}–${yearText(b)}"
    case _                  => ""

  private[catalogue] def span(start: Year, end: Year): Option[Place.Period] =
    Option.when(!start.follows(end))(Place.Period(start = Some(start), end = Some(end)))

  final case class LinkedItem(
      ref: LinkedItem.Ref,
      itemClass: Option[LinkedItem.ItemClass],
      period: Option[Place.Period]
  )

  object LinkedItem:
    type Ref = Ref.T
    object Ref extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Ref = carry(raw)
      private[places] def rawOf(value: Ref): String = unwrap(value)
    type ItemClass = ItemClass.T
    object ItemClass extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ItemClass = carry(raw)
      private[places] def rawOf(value: ItemClass): String = unwrap(value)
    type ClassLabel = ClassLabel.T
    object ClassLabel extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ClassLabel = carry(raw)
      private[places] def rawOf(value: ClassLabel): String = unwrap(value)

  final case class Evidence(
      id: Place.Id,
      label: Place.Label,
      kind: Place.Kind,
      featureTypes: Vector[FeatureType],
      timePeriods: Vector[TimePeriod],
      start: Option[Year],
      end: Option[Year],
      items: Vector[LinkedItem] = Vector.empty,
      descriptions: Vector[Description] = Vector.empty
  )

  final case class Candidate(id: Place.Id, label: Place.Label, kind: Place.Kind)

  enum Proposal derives CanEqual:
    case Reclassify(
        id: Place.Id,
        label: Place.Label,
        from: Place.Kind,
        to: Place.Kind,
        period: Option[Place.Period],
        reason: Rationale,
        evidence: Vector[Line]
    )
    case Merge(
        id: Place.Id,
        label: Place.Label,
        into: Place.Id,
        intoLabel: Place.Label,
        reason: Rationale,
        evidence: Vector[Line]
    )
    case Review(id: Place.Id, label: Place.Label, reason: Rationale, evidence: Vector[Line])

    def id: Place.Id

    def detail: Line =
      def shown(lines: Vector[Line]): String =
        if lines.isEmpty then "" else lines.map(Line.rawOf).mkString(" [", "; ", "]")
      this match
        case Reclassify(_, label, from, to, period, reason, evidence) =>
          val dated = period.fold("")(p => s", period ${periodText(p)}")
          Line.lifted(
            s"${Place.Label.rawOf(label)}: ${Place.Kind.rawOf(from)} → ${Place.Kind.rawOf(to)}$dated — " +
              s"${Rationale.rawOf(reason)}${shown(evidence)}"
          )
        case Merge(_, label, into, intoLabel, reason, evidence) =>
          Line.lifted(
            s"${Place.Label.rawOf(label)}: merge into ${Place.Id.rawOf(into)} ${Place.Label.rawOf(intoLabel)} — " +
              s"${Rationale.rawOf(reason)}${shown(evidence)}"
          )
        case Review(_, label, reason, evidence) =>
          Line.lifted(s"${Place.Label.rawOf(label)}: review — ${Rationale.rawOf(reason)}${shown(evidence)}")

    private[catalogue] def fixable: Boolean = this match
      case Review(_, _, _, _)              => false
      case Reclassify(_, _, _, _, _, _, _) => true
      case Merge(_, _, _, _, _, _)         => true

  def duplicateOf(label: Place.Label): Option[Place.Label] = Place.Label.rawOf(label).trim match
    case withdrawnDuplicate(named) => Option(named).map(_.trim).filter(_.nonEmpty).map(Place.Label.lifted)
    case _                         => None

  def duplicateKeys(name: Place.Label): Vector[Geocode.Key] =
    (Geocode.Key.ofLabel(name) +: Place.Label
      .rawOf(name)
      .split("/")
      .toVector
      .map(part => Geocode.Key.ofLabel(Place.Label.lifted(part)))).flatMap(Geocode.Key.present).distinct

  def evidenceOf(e: Evidence): Vector[Line] =
    val types = Option.when(e.featureTypes.nonEmpty)(
      s"Pleiades types: ${e.featureTypes.map(FeatureType.rawOf).mkString(", ")}"
    )
    val periods = Option.when(e.timePeriods.nonEmpty)(
      s"Pleiades periods: ${e.timePeriods.map(TimePeriod.rawOf).mkString(", ")}"
    )
    val items = e.items.flatMap(item =>
      item.itemClass.map(itemClass =>
        s"${LinkedItem.Ref.rawOf(item.ref)}: " +
          wikidataClasses.get(itemClass).fold(LinkedItem.ItemClass.rawOf(itemClass))(LinkedItem.ClassLabel.rawOf) +
          item.period.fold("")(p => s" ${periodText(p)}")
      )
    )
    val described = e.descriptions.headOption.map(d => s"described as \"${Description.rawOf(d)}\"")
    (types.toVector ++ periods.toVector ++ items ++ described.toVector).map(Line.lifted)

  def polityPeriod(e: Evidence, extant: Year): Option[Place.Period] =
    val own =
      for
        start <- e.start
        end <- e.end
        if extant.follows(end)
        period <- span(start = start, end = end)
      yield period
    own.orElse(e.items.flatMap(_.period).headOption)

  private def kindOf(name: String): Place.Kind = Place.Kind.lifted(name)

  def propose(e: Evidence, candidates: Vector[Candidate], extant: Year): Option[Proposal] =
    val types = e.featureTypes.map(FeatureType.normalised).toSet
    val evidence = evidenceOf(e)
    val label = Place.Label.rawOf(e.label)
    def reclassified(to: Place.Kind, period: Option[Place.Period], reason: String): Proposal =
      Proposal.Reclassify(
        id = e.id,
        label = e.label,
        from = e.kind,
        to = to,
        period = period,
        reason = Rationale.lifted(reason),
        evidence = evidence
      )
    def to(kind: Place.Kind, reason: String): Option[Proposal] =
      Option.when(kind != e.kind)(reclassified(kind, None, reason))
    duplicateOf(e.label) match
      case Some(named) =>
        val asked = Place.Label.rawOf(named)
        candidates.filter(_.id != e.id) match
          case Vector(only) =>
            Some(
              Proposal.Merge(
                id = e.id,
                label = e.label,
                into = only.id,
                intoLabel = only.label,
                reason = Rationale.lifted(s"withdrawn by Pleiades as a duplicate of '$asked'"),
                evidence = evidence
              )
            )
          case Vector() =>
            Some(
              Proposal.Review(
                e.id,
                e.label,
                Rationale.lifted(s"withdrawn by Pleiades as a duplicate of '$asked'; no seed place has that name"),
                evidence
              )
            )
          case several =>
            Some(
              Proposal.Review(
                e.id,
                e.label,
                Rationale.lifted(
                  s"withdrawn by Pleiades as a duplicate of '$asked'; ${several.size} seed places have that name " +
                    s"(${several.map(c => Place.Id.rawOf(c.id)).mkString(", ")})"
                ),
                evidence
              )
            )
      case None if withdrawn.matches(label.trim) =>
        Some(
          Proposal.Review(e.id, e.label, Rationale.lifted("withdrawn by Pleiades, with no replacement named"), evidence)
        )
      case None if e.kind == kindOf("feature") => None
      case None                                =>
        val settled = types.intersect(siteTypes)
        val keepSite = e.kind == kindOf("site") && settled.nonEmpty
        val admin = if keepSite then Set.empty[FeatureType] else types.intersect(polityTypes)
        if admin.nonEmpty then
          val period = polityPeriod(e, extant)
          def stated(p: Place.Period): Boolean = e.start == p.start && e.end == p.end
          val note = period match
            case Some(p) if !stated(p) => "an administrative unit (a polity); the period from the linked Wikidata item"
            case Some(_)               => "an administrative unit (a polity)"
            case None => "an administrative unit (a polity); no source states its period — add one by hand"
          val write = period.filterNot(stated)
          if e.kind == kindOf("polity") && write.isEmpty then None
          else Some(reclassified(kindOf("polity"), write, note))
        else if types.intersect(peopleTypes).nonEmpty && !keepSite then
          to(kindOf("people"), "a people or civic tribe — a group of persons, not a territory")
        else if settled.nonEmpty && !regionAside.matches(label) then
          to(
            kindOf("site"),
            s"a settlement (${settled.toVector.map(FeatureType.rawOf).sorted.mkString(", ")}), not a region"
          )
        else if e.kind != kindOf("polity") && e.items.exists(_.itemClass.contains(wikidataPolity)) then
          Some(
            Proposal.Review(
              e.id,
              e.label,
              Rationale.lifted(
                "the linked Wikidata item is a historical country — a polity, or a region named after one"
              ),
              evidence
            )
          )
        else None
