package com.histmersion
package util.problem
import com.histmersion.util.nonempty.NonEmptyVector

import scala.reflect.TypeTest

import hearth.typename.TypeName as Named

import io.github.iltotore.iron.RefinedType
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

sealed trait Problem extends Product, Serializable

object Problem:

  type TypeName = TypeName.T
  object TypeName extends Newtype[String, Pure]:
    def of(name: Newtype.TypeName): TypeName =
      val named = name.text.split('.').toVector.dropWhile(_.headOption.forall(_.isLower))
      TypeName(
        (if named.size > 1 && named.lastOption.contains("Wire") then named.dropRight(1) else named).mkString(".")
      )

    def of[A, C](newtype: Newtype[A, C])(using Named[newtype.T]): TypeName = of(newtype.typeName)

    def named[A](using named: Named[A]): TypeName = of(Newtype.TypeName.of(named))

  import Constraint.{Description, Name}

  final case class Constraint(name: Name, description: Description)

  object Constraint:
    type Name = Name.T
    object Name extends Newtype[String, Pure]

    type Description = Description.T
    object Description extends Newtype[String, Pure]

    def of(constraint: Newtype.Constraint): Constraint =
      Constraint(Name(s"${constraint.name}"), Description(s"${constraint.description}"))

  type Raw = Raw.T
  object Raw extends Newtype[String, Pure]:
    def of(number: Long): Raw = Raw(s"$number")

    def of[T](value: T)(using RefinedType.Mirror[T]): Raw = Raw(s"$value")

    def of(value: scala.reflect.Enum): Raw = Raw(value.toString)

  type Field = Field.T
  object Field extends Newtype[String, Pure]:
    def of[T](value: T)(using RefinedType.Mirror[T]): Field = Field(s"$value")

  type Where = Where.T
  object Where extends Newtype[String, Pure]:
    def of[T](value: T)(using RefinedType.Mirror[T]): Where = Where(s"$value")

    extension (at: Where) def in(outer: Where): Where = Where(s"$at in $outer")

  type Share = Share.T
  object Share extends Newtype[Double, Pure]:
    def of[T](ratio: T)(using RefinedType.Mirror[T] { type BaseType = Double }): Share = Share(s"$ratio".toDouble)

    def read(digits: String): Option[Share] = digits.toDoubleOption.map(Share(_))

  type Count = Count.T
  object Count extends Newtype[Long, Pure]:
    def of[T](value: T)(using RefinedType.Mirror[T] { type BaseType <: Long | Int }): Count = Count(s"$value".toLong)

    def read(digits: String): Option[Count] = digits.toLongOption.map(Count(_))

  type Millis = Millis.T
  object Millis extends Newtype[Long, Pure]:
    def of(duration: scala.concurrent.duration.FiniteDuration): Millis = Millis(duration.toMillis)

    def of[T](value: T)(using RefinedType.Mirror[T] { type BaseType <: Long | Int }): Millis = Millis(s"$value".toLong)

    def read(digits: String): Option[Millis] = digits.toLongOption.map(Millis(_))

    extension (m: Millis)
      def duration: scala.concurrent.duration.FiniteDuration =
        scala.concurrent.duration.FiniteDuration(s"$m".toLong, "ms")

  type EpochMs = EpochMs.T
  object EpochMs extends Newtype[Long, Pure]

  type Sentence = Sentence.T
  object Sentence extends Newtype[String, Pure]:
    extension (sentence: Sentence)
      @tolerated(LintRule.G60Unrecognised, "pending G60 (only the stored column's reader builds Unrecognised)")
      def kept: Problem = Stored.Unrecognised(Stored.Text(sentence.value))

  type SettingKey = SettingKey.T
  object SettingKey extends Newtype[String, Pure]:
    def of[T](value: T)(using RefinedType.Mirror[T] { type BaseType = String }): SettingKey = SettingKey(s"$value")

  enum Group derives CanEqual:
    case Invalid, NotFound, Conflict, Refused, Upstream, Io, Config, Plugin, Run, Content, Internal, Unclassified,
      Stored, Relayed

  sealed trait Invalid extends Problem

  object Invalid:

    final case class Malformed(typeName: TypeName, constraint: Constraint, raw: Raw, at: Vector[Field]) extends Invalid

    object Malformed:
      def here(typeName: TypeName, constraint: Constraint, raw: Raw): Malformed =
        Malformed(typeName, constraint, raw, Vector.empty)

    final case class Unknown(typeName: TypeName, raw: Raw, known: Vector[Raw], at: Vector[Field]) extends Invalid

    object Unknown:
      def here(typeName: TypeName, raw: Raw, known: Vector[Raw]): Unknown = Unknown(typeName, raw, known, Vector.empty)

    final case class Unreadable(typeName: TypeName, raw: Raw, examples: Vector[Raw], at: Vector[Field]) extends Invalid

    object Unreadable:
      def here(typeName: TypeName, raw: Raw, examples: Vector[Raw]): Unreadable =
        Unreadable(typeName, raw, examples, Vector.empty)

    final case class Misplaced(field: Field, under: Field, at: Vector[Field]) extends Invalid

    object Misplaced:
      def here(field: Field, under: Field): Misplaced = Misplaced(field, under, Vector.empty)

    final case class Repeated(typeName: TypeName, raw: Raw, at: Vector[Field]) extends Invalid

    object Repeated:
      def here(typeName: TypeName, raw: Raw): Repeated = Repeated(typeName, raw, Vector.empty)

    final case class Ambiguous(typeName: TypeName, raw: Raw, count: Count, at: Vector[Field]) extends Invalid

    object Ambiguous:
      def here(typeName: TypeName, raw: Raw, count: Count): Ambiguous = Ambiguous(typeName, raw, count, Vector.empty)

    final case class Undeclared(field: Field, declared: Vector[Field], at: Vector[Field]) extends Invalid

    object Undeclared:
      def here(field: Field, declared: Vector[Field]): Undeclared = Undeclared(field, declared, Vector.empty)

    final case class Wrapped(typeName: TypeName, raw: Raw, member: Field, at: Vector[Field]) extends Invalid

    object Wrapped:
      def here(typeName: TypeName, raw: Raw, member: Field): Wrapped = Wrapped(typeName, raw, member, Vector.empty)

    final case class StoredOn(typeName: TypeName, item: Raw, owner: Raw, at: Vector[Field]) extends Invalid

    object StoredOn:
      def here(typeName: TypeName, item: Raw, owner: Raw): StoredOn = StoredOn(typeName, item, owner, Vector.empty)

    final case class Missing(field: Field, at: Vector[Field]) extends Invalid

    object Missing:
      def here(field: Field): Missing = Missing(field, Vector.empty)

    final case class OutOfRange(typeName: TypeName, raw: Raw, bounds: Bounds, at: Vector[Field]) extends Invalid

    object OutOfRange:
      def here(typeName: TypeName, raw: Raw, bounds: Bounds): OutOfRange =
        OutOfRange(typeName, raw, bounds, Vector.empty)

    final case class Inverted(start: Year, end: Year, at: Vector[Field]) extends Invalid

    object Inverted:
      def here(start: Year, end: Year): Inverted = Inverted(start, end, Vector.empty)

    final case class OutOfTime(year: Year, least: Year, greatest: Year, at: Vector[Field]) extends Invalid

    final case class Unparsable(format: Io.Format, where: Where, damage: Io.Damage, at: Vector[Field]) extends Invalid

    type Year = Year.T
    object Year extends Newtype[Long, Pure]:
      def read(digits: String): Option[Year] = digits.toLongOption.map(Year(_))

      def of[T](value: T)(using RefinedType.Mirror[T] { type BaseType <: Long | Int }): Year = Year(s"$value".toLong)

    final case class Inconsistent(fields: NonEmptyVector[Field], rule: Exclusion, at: Vector[Field]) extends Invalid

    object Inconsistent:
      def here(fields: NonEmptyVector[Field], rule: Exclusion): Inconsistent = Inconsistent(fields, rule, Vector.empty)

    final case class Reference(form: Form, at: Vector[Field]) extends Invalid

    object Reference:
      def here(form: Form): Reference = Reference(form, Vector.empty)

    final case class Broken(rule: Rule, at: Vector[Field]) extends Invalid

    object Broken:
      def here(rule: Rule): Broken = Broken(rule, Vector.empty)

    enum CronPart derives CanEqual:
      case Minute, Hour, DayOfMonth, Month, DayOfWeek

    enum CronFlaw derives CanEqual:
      case NotNumber(stated: Raw, least: Count, greatest: Count)

      case Step(stated: Raw)

      case Slashes(stated: Raw)

      case Backwards(stated: Raw)

      case NotRange(stated: Raw)

    enum Rule derives CanEqual:
      case CronFields(stated: Raw, shortcuts: Vector[Raw])

      case CronField(stated: Raw, part: CronPart, flaw: CronFlaw)

      case CronNeverFires(stated: Raw)

      case CronTooOften(stated: Raw, gap: Count, least: Count)

      case ZoomWithin(zoom: Count, greatest: Count)

      case TileWithin(x: Count, y: Count, zoom: Count)

      case IdentifierGiven

      case IdentifierKind(stated: Raw)

      case ActivityPage(stated: Raw)

      case ActivityPageTime(stated: Raw)

      case LogPage(stated: Raw)

      case EventCatalogue(stated: Raw, known: Vector[Raw])

      case CitekeyUnchanged(citekey: Raw)

      case CitekeyLinkShaped(citekey: Raw)

      case AssetBase64(asset: Raw, reported: External.Reported)

      case AssetEmpty(asset: Raw)

      case AssetBytes(asset: Raw, bytes: Count, limit: Count)

      case RunsCompared

      case RunRepeated

      case RunsPipeline(run: Raw, pipeline: Raw, first: Raw, firstPipeline: Raw)

      case RunsTarget(run: Raw, target: Raw, first: Raw, firstTarget: Raw)

      case QueryGiven

      case RegexTime(limit: Millis)

      case RegexValid(description: External.Reported, position: Option[Count], pattern: Raw)

      case MergeId(stated: Raw)

      case DoiRecorded(purpose: Purpose)

      case UpstreamRecord

      case UploadGiven

      case UploadBytes(bytes: Count, limit: Count)

      case InlineBytes(bytes: Count, limit: Count)

      case Base64Decodable(reported: External.Reported)

      case PathOrBase64

      case ServerSees

      case OriginalForReocr

      case OriginalForDownload

      case Frontmatter

      case NoteCitekey

      case FilterRecorded

      case RegionWithin(x: Count, y: Count, w: Count, h: Count, width: Count, height: Count)

      case ReviewLibraryWide

      case EnrichLibraryWide

      case SeedGoal

      case WatchGoal

      case EnrichCron

      case HintSettings

      case HintUntil

      case HintTargets

      case CronGiven

      case ChainGiven

      case HintConfig(allowed: Vector[Raw])

      case RoundsWithin(stated: Count, least: Count, cap: Count)

      case RoleUsed(owner: RoleOwner, name: Raw, role: Raw, roles: Vector[Raw])

      case PointOnly(place: Raw, label: Raw)

      case NameByHand(name: Raw, place: Raw, label: Raw)

      case FocusRegion(name: Raw, known: Vector[Raw])

      case FocusDeeper(extract: Count)

      case LabelsUnranged

      case SeaFloorUnranged

      case ProviderOf(model: Raw, provider: Raw)

      case OpencodeModelShape(model: Raw)

      case HostProvider(provider: Raw)

      case OptionOf(option: Raw, owner: Raw, pipeline: Raw)

      case NewArticleFilter(target: Raw)

      case NewArticleTitle(target: Raw)

    enum RoleOwner derives CanEqual:
      case Pipeline

      case Manager

    enum Purpose derives CanEqual:
      case Lookup

      case References

      case Assessment

      case Citations

    final case class Bounds(least: Option[Raw], greatest: Option[Raw])

    enum Exclusion:
      case Together

      case OneOf

      case AtMostOne

      case AtLeastOne

      case Ordered

      case Same

      case Distinct

    enum Form:
      case Bare

      case EmptyValue

      case EnvName(name: Raw)

      case NoEntry(vault: Raw)

      case VaultName(name: Raw)

    def malformed(refusal: Newtype.Refusal): Invalid =
      Malformed.here(TypeName.of(refusal.typeName), Constraint.of(refusal.constraint), Raw(s"${refusal.raw}"))

  sealed trait NotFound extends Problem

  object NotFound:

    final case class Entity(typeName: TypeName, key: Raw) extends NotFound

    final case class Copy(work: Raw, answers: Vector[Answer]) extends NotFound

    final case class Answer(fetcher: Fetcher, said: Said, why: Problem)

    type Fetcher = Fetcher.T
    object Fetcher extends Newtype[String, Pure]

    enum Said derives CanEqual:
      case Miss(absence: Absence)
      case Refused(refusal: Refusal)

    enum Absence derives CanEqual:
      case NoIdentifier, NotHeld, Unanswered, RateLimited, Unconfigured

    enum Refusal derives CanEqual:
      case BotChallenge, LendingOnly, NoEntitlement, LicenceForbids

    final case class Listed(typeName: TypeName, key: Raw, listing: Listing) extends NotFound

    enum Listing:
      case Merges

    final case class Name(place: Raw, label: Raw, name: Raw, lang: Raw, has: Vector[Raw]) extends NotFound

    final case class Undownloaded(layer: Raw, fetch: Raw) extends NotFound

    final case class SetByHand(place: Raw, label: Raw) extends NotFound

    final case class Dangling(typeName: TypeName, key: Raw, from: Where, within: Scope) extends NotFound

    enum Scope:
      case Bundle

      case BundleOrHere

      case Gazetteer

  sealed trait Conflict extends Problem

  object Conflict:

    final case class AlreadyExists(typeName: TypeName, key: Raw) extends Conflict

    final case class Renamed(typeName: TypeName, asked: Raw, now: Raw) extends Conflict

    final case class Aliased(typeName: TypeName, key: Raw, of: Raw) extends Conflict

    final case class OldKey(typeName: TypeName, asked: Raw, now: Raw, action: Action) extends Conflict

    final case class Collides(typeName: TypeName, key: Raw, by: Raw) extends Conflict

    final case class Claimed(typeName: TypeName, key: Raw, clash: Clash) extends Conflict

    enum Action:
      case Delete, Rename

    enum Clash:
      case Taken

      case Removed

      case OldKeyOf(of: Raw)

    final case class Stale(typeName: TypeName, key: Raw, sent: Stamp, stored: Stamp) extends Conflict

    final case class WrongState(typeName: TypeName, key: Raw, is: State, wanted: Vector[State]) extends Conflict

    final case class Busy(activity: Activity) extends Conflict

    final case class ServerHeld(holder: Raw) extends Conflict

    final case class Undrained(busy: NonEmptyVector[Raw], waited: Count) extends Conflict

    final case class Referenced(typeName: TypeName, key: Raw, by: TypeName, count: Count) extends Conflict

    final case class Referred(place: Raw, label: Raw, refs: NonEmptyVector[Reference]) extends Conflict

    final case class Reference(count: Count, by: Referrer)

    enum Referrer derives CanEqual:
      case Events, Attestations, AssetLinks, ChildPlaces, ManualNames

      case OnlyPlaceOf

    final case class Held(subject: Where, hold: Hold) extends Conflict

    final case class Job(job: Raw, status: State, control: Control) extends Conflict

    enum Control:
      case OnePiece(kind: Raw)

      case Unrecognised

      case Ended

      case AlreadyPaused

      case NotStarted

      case PausedBeforeRestart

      case NotPaused

    enum Hold:
      case Open

      case SameWork(here: Raw, basis: Raw)

      case Folds(gate: Raw, decided: Raw, into: Raw)

      case Merges

      case Renames

      case Renumbers

      case Carries(decided: Raw)

      case Stale

      case Conditional(on: Raw, when: Raw, now: Option[Raw])

      case Collides

      case PlanChanged(sent: Raw)

      case TextNotSent(decided: Raw)

      case CitekeyOfAnother(citekey: Raw)

      case CitekeyTaken(citekey: Raw)

      case StoredAs(citekey: Raw)

      case Focus(goal: Raw)

    type Stamp = Stamp.T
    object Stamp extends Newtype[String, Pure]

    type State = State.T
    object State extends Newtype[String, Pure]:
      def of[T](value: T)(using RefinedType.Mirror[T]): State = State(s"$value")

    enum Activity:
      case Restore, MergeApply, CalibreGui, TileRequests

      case CodexRun

  sealed trait Refused extends Problem

  object Refused:

    final case class Policy(rule: Rule) extends Refused

    final case class Disabled(
        feature: Feature,
        setting: SettingKey,
        variable: Option[SettingKey],
        effect: Option[Effect]
    ) extends Refused

    enum Effect derives CanEqual:
      case WritesLibrary

      case Unauthorised

    final case class Space(work: Work, needs: Count, on: Io.Path, free: Count, least: Count) extends Refused

    final case class Unauthenticated(credential: Credential) extends Refused

    final case class Misdirected(host: Raw) extends Refused

    enum Credential derives CanEqual:
      case ApiKey

      case RunToken

    enum Work derives CanEqual:
      case Layer(title: Raw)

      case SeaFloor

      case Gebco

      case Labels

    enum Rule:
      case OneStatement

      case LegalOnly

      case ReadOnly

      case LendingOnly

      case RangesOnly

      case RegistrationOver

      case PersonOnly

      case PersonHeldSetting

      case TokenOtherAgent

      case PlanOutsideLocal

      case ClaudeCodeOutsideLocal

      case CodexOutsideLocal

      case OpencodeChatgptOutsideLocal

      case OrdinaryUsageDenied

      case CrossSite

      case NetworkNotAccepted

      case NetworkRefused

      case UndeclaredProxy

    type Feature = Feature.T
    object Feature extends Newtype[String, Pure]

  sealed trait Upstream extends Problem

  object Upstream:

    final case class Http(
        upstream: Name,
        url: Url,
        status: Status,
        body: External.ReplyExcerpt,
        at: Vector[Field]
    ) extends Upstream

    object Http:
      def here(upstream: Name, url: Url, status: Status, body: External.ReplyExcerpt): Http =
        Http(upstream, url, status, body, Vector.empty)

    final case class Challenged(upstream: Name, url: Url, status: Status, at: Vector[Field]) extends Upstream

    object Challenged:
      def here(upstream: Name, url: Url, status: Status): Challenged = Challenged(upstream, url, status, Vector.empty)

    final case class Limited(upstream: Name, until: Option[EpochMs]) extends Upstream

    final case class Unasked(why: Problem) extends Upstream

    final case class Offline(upstream: Name, until: Option[EpochMs]) extends Upstream

    final case class Changed(upstream: Name) extends Upstream

    final case class Rebuilt(url: Url) extends Upstream

    final case class Mislisted(url: Url, size: Count, listed: Count, build: Raw) extends Upstream

    final case class Unreachable(
        upstream: Name,
        url: Url,
        reported: External.Reported,
        at: Vector[Field]
    ) extends Upstream

    object Unreachable:
      def here(upstream: Name, url: Url, reported: External.Reported): Unreachable =
        Unreachable(upstream, url, reported, Vector.empty)

    final case class Timeout(upstream: Name, url: Url, after: Millis, at: Vector[Field]) extends Upstream

    object Timeout:
      def here(upstream: Name, url: Url, after: Millis): Timeout = Timeout(upstream, url, after, Vector.empty)

    final case class Unanswered(upstream: Name, url: Url, reported: External.Reported) extends Upstream

    final case class BadReply(
        upstream: Name,
        url: Url,
        expected: Shape,
        reported: External.Reported,
        at: Vector[Field]
    ) extends Upstream

    final case class CallFailed(upstream: Name, why: Problem) extends Upstream

    final case class CallThrew(upstream: Name, reported: External.Reported) extends Upstream

    final case class Replied(upstream: Name, said: External.Reported) extends Upstream

    final case class McpServer(status: Raw) extends Upstream

    object BadReply:
      def here(upstream: Name, url: Url, expected: Shape, reported: External.Reported): BadReply =
        BadReply(upstream, url, expected, reported, Vector.empty)

    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      def of[T](value: T)(using RefinedType.Mirror[T]): Name = Name(s"$value")

    type Url = Url.T
    object Url extends Newtype[String, Pure]:
      def of[T](value: T)(using RefinedType.Mirror[T]): Url = Url(s"$value")

    type Status = Status.T
    object Status extends Newtype[Int, Pure]:
      def read(digits: String): Option[Status] = digits.toIntOption.map(Status(_))

      val NotFound: Status = Status(404)
      val Unauthorized: Status = Status(401)
      val Forbidden: Status = Status(403)

      extension (s: Status)
        def refusesAccess: Boolean = s == Unauthorized || s == Forbidden

        def isNotFound: Boolean = s == NotFound

        def wantsPayment: Boolean = s == PaymentRequired

        def asksToWait: Boolean = s == TooManyRequests

        def isServerError: Boolean = s.value >= 500 && s.value < 600

      val PaymentRequired: Status = Status(402)
      val TooManyRequests: Status = Status(429)

    enum Shape:
      case Json, Document, Range

  sealed trait Io extends Problem

  object Io:

    final case class File(op: Access, path: Path, reported: External.Reported) extends Io

    final case class Wrong(path: Path, expected: Kind) extends Io

    final case class Corrupt(format: Format, at: Where, damage: Damage) extends Io

    final case class Process(tool: Tool, ending: Ending) extends Io

    final case class Database(op: DbOp, reported: External.Reported) extends Io

    final case class Entry(archive: Format, entry: Path, fault: Fault) extends Io

    final case class Absent(held: Held, path: Path, setting: Option[SettingKey]) extends Io

    final case class Hashed(path: Path, expected: Raw, found: Raw) extends Io

    enum Held derives CanEqual:
      case GazetteerSeed

      case GazetteerManifest

      case LpfFiles

      case SeedFiles

      case CodexHome

    final case class Extract(extract: Raw, pinning: Pinning) extends Io

    enum Pinning derives CanEqual:
      case Unlisted(manifest: Path)

      case NotBuilt(manifest: Path)

      case Mismatch(version: Raw, path: Path, found: Raw, pinned: Raw)

      case Unhosted(
          version: Raw,
          file: Raw,
          path: Path,
          sha256: Raw,
          bytes: Count,
          setting: SettingKey,
          variable: SettingKey
      )

    final case class Oversize(path: Path, megabytes: Count, setting: SettingKey) extends Io

    enum Fault:
      case Missing

      case Omitted

      case Unlisted

      case Repeated

      case Foreign

      case Ahead(first: Path)

      case Unreferenced

      case Dangling(uses: Count)

      case Differs(measure: Measure, listed: Raw, found: Raw)

    enum Measure:
      case Sha256, Bytes, Lines, Entries

    type Path = Path.T
    object Path extends Newtype[String, Pure]:
      def of[T](value: T)(using RefinedType.Mirror[T]): Path = Path(s"$value")

    type Tool = Tool.T
    object Tool extends Newtype[String, Pure]

    type ExitCode = ExitCode.T
    object ExitCode extends Newtype[Int, Pure]:
      def read(digits: String): Option[ExitCode] = digits.toIntOption.map(ExitCode(_))

    enum Access:
      case Read, Write, Create, Delete, Move

    enum Kind:
      case File, Directory, Present, Executable, Listed, OnPath

      case OnDisk

      case Inside(directory: Path)

    enum Format:
      case Bundle, Tar, Json, Png, PmTiles, Pdf, Image, Text, Hocon, Yaml, Xml, Kit, Zip, GeoJson, WebP, Gzip, Mvt,
        GeoTiff

    enum Damage:
      case Checksum, Truncated, Undecodable

      case Length(expected: Count, found: Count)

      case Unreadable(reported: External.Reported)

      case Newer(found: Raw, reads: Raw)

      case Schema(found: Count, reads: Count)

      case Structure(flaw: Flaw)

      case Foreign

      case Bytes(expected: Count, found: Count)

      case Inflate(reported: External.Reported)

      case Unsupported(variant: Variant)

      def in(format: Format, at: Where): Corrupt = Corrupt(format, at, this)

    enum Flaw derives CanEqual:
      case NotFeatureCollection

      case NoLandPolygons

      case NotArray

      case NoBuild

      case NoImageHeader

      case NegativeAt(quantity: Quantity, byte: Count)

      case DirectorySize(size: Count)

      case NegativeEntry(entry: Count)

      case OffsetOutside(offset: Count)

      case NegativeLength(length: Count)

      case TooDeep

      case RootOutside

      case MetadataOver

      case PrefixTooLong

      case PrefixIncomplete

      case PrefixInvalid

      case ChunkTruncated

      case StreamTruncated

      case NotVp8l

      case TransformTwice

      case CacheSize

      case SymbolOutside

      case CodeLengthsOver

      case CodeLengthsPast

      case ReferenceOutside

      case CacheWithout

      case CacheIndexOutside

      case RangeBytes(got: Count, asked: Count)

      case NotLittleEndian

      case NoTag(tag: Count)

      case NoStripOffsets

      case NoPixelScale

      case NoTiePoint

      case NoStripForRow(row: Count)

      def in(format: Format, at: Where): Corrupt = Damage.Structure(this).in(format, at)

    enum Quantity derives CanEqual:
      case Offset, Length

    enum Variant derives CanEqual:
      case PngLayout(colour: Count, depth: Count, interlace: Count)

      case PngFilter(filter: Count)

      case LossyWebP

      case NoLossless

      case Vp8lVersion

      case SpecVersion(found: Count, reads: Count)

      case Compression(found: Raw, reads: Raw)

      case BigTiff

      case SampleBits(bits: Count)

      case TiffCompression(code: Count)

      case Bands(count: Count)

      case Planar(configuration: Count)

      case SampleFormat(format: Count)

      case Tiled

      def in(format: Format, at: Where): Corrupt = Damage.Unsupported(this).in(format, at)

    enum Ending:
      case Exited(code: ExitCode, stderr: External.Stderr)

      case TimedOut(after: Millis)

      case NotStarted(reported: External.Reported)

      case Unanswered(request: Raw)

    enum DbOp:
      case Connect, Query, Migrate

  sealed trait Config extends Problem

  object Config:

    final case class Setting(key: SettingKey, fault: Fault) extends Config

    final case class Unavailable(capability: Capability) extends Config

    final case class Unbuilt(scope: Scope, why: NonEmptyVector[Problem]) extends Config

    final case class Unchanged(why: Problem) extends Config

    final case class Drained(component: Raw, drain: Drain) extends Config

    final case class ApiKeyLogin(method: Raw) extends Config

    final case class FloorsUnread(from: FloorsFrom, why: NonEmptyVector[Problem]) extends Config

    enum FloorsFrom derives CanEqual:
      case Saved

      case Setting(key: SettingKey)

    final case class ReadAt(file: Io.Path, at: Io.Path, why: NonEmptyVector[Problem]) extends Config

    enum Drain derives CanEqual:
      case InUse(seconds: Count)

      case ClosedInUse

      case Unclosed(seconds: Count)

    final case class Cycle(scopes: NonEmptyVector[Scope]) extends Config

    final case class Unpriced(model: Run.Model, metered: Option[Metered]) extends Config

    final case class Definition(file: Raw, flaw: Flaw) extends Config

    enum Flaw derives CanEqual:
      case NoHeader

      case HeaderUnclosed

      case HeaderNotMapping

      case HeaderUnparsable(reported: External.Reported)

      case NotList(field: Field, value: Raw)

      case NoName

      case NameNotFile(named: Raw)

      case NoDescription

      case RoleUnknown(roles: Vector[Raw])

      case RoleUnused(role: Raw, roles: Vector[Raw])

      case ToolsUnoffered(tools: Vector[Raw], known: Vector[Raw])

      case WebUnknown

      case WritesUnknown

      case TurnsNotPositive

      case RuntimesUnknown(runtimes: Vector[Raw])

      case InteractiveUnset

      case SkillNotNamed(name: Raw)

      case IncludeMissing(include: Raw)

      case SkillMissing(skill: Raw)

      case AudienceUnknown(audience: Raw)

      case MarkerUnclosed(audience: Raw)

      case MarkerNested(audience: Raw, outer: Raw)

      case MarkerUnopened(audience: Raw)

      case ToolUnknown(tool: Raw)

      case DescriptionLong

    final case class Exposed(bind: Raw, reach: Raw, exposure: Exposure) extends Config

    enum Exposure derives CanEqual:
      case Unlisted

      case NoKey

    final case class ProxyUndeclared(publicUrl: Raw) extends Config

    final case class WildcardOverlap(wildcard: Raw, address: Raw) extends Config

    final case class BindRepeated(address: Raw, again: Raw) extends Config

    enum Metered:
      case ApiKey(provider: Upstream.Name)

      case Opencode

    enum Fault:
      case Empty

      case Unset(variable: SettingKey)

      case Malformed(raw: Raw)

      case Unknown(raw: Raw)

      case NotSize(raw: Raw)

      case NotPositiveSeconds(raw: Raw, variable: SettingKey)

      case PoolOverConnections(pool: Count, limit: SettingKey, connections: Count, most: Count, reserved: Count)

      case Unregistered(id: Raw)

      case Defaulted(raw: Raw, known: Vector[Raw], used: Raw)

      case NoPlugin(id: Raw)

      case Conflicts(other: SettingKey)

      case Block

      case WrongKind(expected: ValueKind, found: ValueKind)

      case Unreadable(reported: External.Reported)

      case Undeclared

      case NotInDefaults

      case OutsideRoot

      case Credential(variable: Option[SettingKey])

      case Rejected(upstream: Upstream.Name, status: Upstream.Status)

      case Literal

      case Substituted

      case Included(file: Io.Path)

      case NotReadBack

      case KeyNeeded(needs: External.PluginSaid)

    enum ValueKind:
      case Text, Number, Flag, List, Block, Null

    enum Capability:
      case Originals, AcquisitionChain, Converter, Agents, Processes, LocalFiles, MediaImport, EventCatalogues,
        AiProviders, GazetteerImport, SourceCollections, Network, CitationAlerts

      case Supervisor

      case SettingsFile

      case HotGraph

      case ClaudeLogin

      case AppServerRead

      case PlanProbe

      case LoginCheck

    type Scope = Scope.T
    object Scope extends Newtype[String, Pure]

  sealed trait Plugin extends Problem

  object Plugin:

    final case class Load(plugin: Id, fault: Fault) extends Plugin

    final case class Rejected(plugin: Id, item: Raw, refusal: Refusal) extends Plugin

    final case class Vault(vault: Id, failure: Retrieval) extends Plugin

    final case class Dependency(plugin: Id, module: Raw, wanted: Raw, shipped: Raw) extends Plugin

    final case class Said(plugin: Id, claim: Claim, text: External.PluginSaid) extends Plugin

    type Id = Id.T
    object Id extends Newtype[String, Pure]

    type Signer = Signer.T
    object Signer extends Newtype[String, Pure]

    enum Fault:
      case Missing, NullComponent, BadDescriptor, Duplicate

      case Threw(reported: External.Reported)

      case SpiMismatch(built: Raw, speaks: Raw)

      case ForeignSpi(speaks: Raw)

      case MissingClass(name: Raw)

      case SignerChanged(pinned: Signer, seen: Signer)

      case NoProvider

      case Taken(by: Raw)

    enum Refusal:
      case NoLicence, NoImage, NoDate

      case LicenceNotAllowed(family: Raw)

      case NotOpen(field: Field, stated: Vector[Raw])

      case NoOpenImage(field: Field, stated: Vector[Raw])

    enum Retrieval:
      case NoVault, NoEntry, Locked

      case Failed(stderr: External.Stderr)

      case Blank(ref: Raw)

      case Absent(ref: Raw)

      case Unread(ref: Raw, exit: Io.ExitCode, stderr: External.Stderr)

      case NoKey(configured: Vector[Raw], seen: Vector[Raw])

      case Key(key: Raw, attempt: Attempt, stderr: Option[External.Stderr])

    enum Attempt:
      case NotConnected, NotTouched, WrongCredentials, ChallengeFailed, Refused

    enum Claim:
      case Unavailable, Rejected, Misconfigured, Failed

  sealed trait Run extends Problem

  object Run:

    final case class Paused(reason: PauseReason, until: Option[EpochMs]) extends Run

    final case class Halted(cause: PauseCause, why: Problem) extends Run

    case object Unstarted extends Run

    case object UploadUnheld extends Run

    final case class NoModel(role: Role, shortfall: Shortfall, passed: Vector[PassedOver]) extends Run

    enum Shortfall derives CanEqual:
      case Unusable
      case Exhausted(floor: Floor, frees: Frees)
      case Unassigned(asked: Asked)

    final case class Skipped(skip: Skip) extends Run

    enum Skip derives CanEqual:
      case Cooling(until: EpochMs)
      case BelowFloor(pool: Raw, reading: Raw)
      case BelowAllowance(limits: NonEmptyVector[Spent])
      case AllowanceUnread(broken: NonEmptyVector[Unread])
      case PlanOnly(role: Role)
      case AllowanceReached(model: Model)

    final case class PassedOver(model: Model, why: NonEmptyVector[Problem]) extends Run

    final case class NotNow(run: Raw, status: Raw, control: Control) extends Run

    final case class AtStep(step: Step, failure: Failure) extends Run

    enum Failure derives CanEqual:
      case Failed(why: NonEmptyVector[Problem])
      case Unsettled(attempts: Count)
      case ProviderDown(why: NonEmptyVector[Problem])
      case BudgetSpent
      case NoValidAnswer(attempts: Count, problems: Vector[Problem])
      case OutputCapped(model: Model, cap: Count, sent: Count, setting: Ceiling)
      case Declined(problems: Vector[Problem])

    final case class AtModel(model: Model, why: NonEmptyVector[Problem]) extends Run

    final case class Failed(why: NonEmptyVector[Problem]) extends Run

    final case class LimitReached(why: Problem, until: EpochMs) extends Run

    case object Interrupted extends Run

    case object Restored extends Run

    final case class CutShort(activity: Conflict.Activity) extends Run

    final case class Cancelled(by: Actor) extends Run

    final case class Draining(since: Option[EpochMs]) extends Run

    final case class Stopped(stop: Stop) extends Run

    enum Stop derives CanEqual:
      case Stalled(step: Count, minutes: Count, times: Count)
      case Silent(step: Count, minutes: Count, stall: Count, of: Count)
      case NoPipeline(pipeline: Raw)
      case PipelineChanged
      case Reordered(seq: Count, recorded: Step, now: Step)
      case CheckpointUnread(seq: Count, step: Step, reported: External.Reported)
      case Vanished
      case Over(budget: Spending)
      case MovedOn(run: Raw)
      case Withdrawn
      case Guard(why: Raw)
      case Unrecorded(activity: Conflict.Activity)

    final case class Needs(need: Need) extends Run

    enum Need derives CanEqual:
      case Text(source: Raw)
      case Body(article: Raw)
      case Login(why: Raw)
      case Probe(exit: Io.ExitCode, said: Option[External.Reported])

    enum Spending derives CanEqual:
      case Usd(spent: Raw, budget: Raw)
      case Tokens(used: Count, budget: Count, weight: Raw)
      case Capped(cap: Cap, amount: Raw)

    enum PauseReason:
      case Requested

    enum PauseCause derives CanEqual:
      case Budget, Interrupted, Requested, Provider, Allowance, PlanQuota, Stalled

    type Role = Role.T
    object Role extends Newtype[String, Pure]:
      def of[T](value: T)(using RefinedType.Mirror[T]): Role = Role(s"$value")

    type Model = Model.T
    object Model extends Newtype[String, Pure]:
      def of[T](value: T)(using RefinedType.Mirror[T]): Model = Model(s"$value")

    type Step = Step.T
    object Step extends Newtype[String, Pure]:
      def of[T](value: T)(using RefinedType.Mirror[T]): Step = Step(s"$value")

    enum Actor:
      case Person

    enum Cap derives CanEqual:
      case Daily, Monthly

    enum Ceiling derives CanEqual:
      case StepMaxTokens

      case StepOwn

    enum Control derives CanEqual:
      case Pause, Resume, Cancel

    enum Floor derives CanEqual:
      case PlanOrAllowance

      case Allowance

    enum Frees derives CanEqual:
      case At(at: EpochMs, model: Model, held: Vector[HeldPool])

      case Released(held: NonEmptyVector[HeldPool])

      case Never

    final case class HeldPool(title: Raw, pool: Raw)

    final case class Spent(limit: Raw, used: Raw, reserve: Raw)

    final case class Unread(target: Raw, why: NonEmptyVector[Problem])

    enum Asked derives CanEqual:
      case Call

      case Listing

  sealed trait Content extends Problem

  object Content:

    final case class Finding(cause: Flaw) extends Content

    final case class Proposal(rule: Requirement, at: Where) extends Content

    final case class Answer(rule: Requirement) extends Content

    final case class NotProposed(problem: Problem) extends Content

    final case class Undecoded(why: Decoding, finish: Option[External.Reported], began: Option[External.ModelSaid])
        extends Content

    enum Decoding:
      case Mismatch(path: Raw, reported: External.Reported)

      case NotJson(reported: External.Reported)

      case Unreadable(reported: External.Reported)

      case NotSchema

    final case class Unplaced(place: Raw, finding: Count)

    enum Flaw:
      case HandWrittenSourcesCited

    enum Requirement:
      case CitesNoSource

      case StandIn

      case ExactTitle

      case ReplaceText

      case AnchorInArticle

      case TooManyClaims(cap: Count, gave: Count)

      case QuoteGiven

      case QuoteInRecords(records: Vector[Raw])

      case KnownCitekey(stated: Raw)

      case ListedCandidate(stated: Raw)

      case EvidenceGiven

      case StatusNamed

      case NotUnassessed

      case EdgeTarget

      case NoSelfEdge

      case PositiveBce(stated: Raw)

      case CeFromOne(stated: Raw)

      case Calibrated(stated: Raw)

      case StartBeforeEnd(start: Raw, end: Raw)

      case HistoricalReckoning

      case YearWithin(greatest: Raw)

      case WithinSourcePeriod(start: Raw, end: Raw, ownStart: Raw, ownEnd: Raw)

      case LinkTarget(target: Raw)

      case UnescapedLinks

      case SettingsGiven

      case KnownItems(unknown: Vector[Raw])

      case ItemsNamed

      case HoldUntil

      case DateGiven(stated: Raw)

      case PriorityWithin(stated: Raw, greatest: Raw)

      case ExistingItems

      case FilterSelects

      case FilterRationale

      case PlanRationale

      case ArticleTitle

      case ArticleFilter

      case SummaryGiven

      case StatusEvidence

      case NotesGiven

      case ClaimGiven

      case NoClaim

      case QuoteInRecord(citekey: Raw)

      case ReasonGiven

      case StatusUnstated(citekey: Raw, status: Raw)

      case QuoteInWindow(best: Share)

      case CenturyAsYear(year: Raw, century: Count)

      case PointerPhrase(phrase: Raw)

      case PlacesResolve(resolved: Count, total: Count, least: Count, missing: Vector[Unplaced])

      case ArticlesGiven

      case TooManyArticles(cap: Count, gave: Count)

      case FilterTooNarrow(line: Raw, total: Count, least: Count)

      case FilterTooBroad(line: Raw, total: Count, most: Count)

      case FilterMisses(line: Raw, returned: Count, cited: Count, share: Count, least: Count, missed: Vector[Raw])

      case TextGiven

      case KnownHeading(section: Raw)

      case NoSourcesCited

      case ParagraphCited(opening: Raw)

      case StillUncited(opening: Raw)

      case SectionPresent(alternatives: Vector[Raw])

      case NoFiller(matches: Raw)

      case ClaimTabled(citekey: Raw)

      case TitleGiven

      case ArticleSummary

      case NotUsedGenerated

      case MethodGenerated

      case NotUsedHandWritten

      case MethodHandWritten

      case ReasonForTabled(citekey: Raw)

      case ReasonForUncited(citekey: Raw)

      case ReasonText(citekey: Raw)

      case TabledAccounted(citekey: Raw)

      case BodyGiven

      case FormatClean(rule: Raw, message: Raw, excerpt: Raw)

      case SubGoalTitle(slug: Raw)

      case QueryGiven

      case QueryWithin(query: Raw, most: Count)

      case DoiGiven(stated: Raw)

      case TooManySubGoals(cap: Count, gave: Count)

      case TooManyQueries(cap: Count, gave: Count)

      case TooManyWorks(cap: Count, gave: Count)

      case PlanGiven

      case GoalPlanRationale

      case Panel(rule: PanelRule)

      case ProposedOnce(slug: Raw)

      case SlugFree

      case ArticleSources(line: Raw, total: Count, least: Count)

      case ArticleOverlap(share: Share, other: Raw, most: Share)

      case ArticlePassed

    enum PanelRule:

      case RecordsCited

      case QuoteInSourceRecord(citekey: Raw, quote: Raw)

      case SeverityKnown(stated: Raw)

      case ProblemStated

      case WhereStated

      case VerdictGiven

      case VerdictKnown(stated: Raw)

      case VerdictShown(verdict: Raw)

      case CitekeyGiven

      case SpotCited

      case SpotVerdict(stated: Raw, known: Vector[Raw])

      case ClaimInArticle

      case RecordRead

      case SpotChecksVerified(verified: Count, required: Count, calls: Count)

      case SlotKnown(stated: Raw, known: Vector[Raw])

      case ExplainBackGiven

      case CriticisedClaimQuoted

      case PairNamed(finding: Raw)

      case ChecklistPair

      case PairOpen(state: Raw)

      case FindingStands

      case ReasonStated

      case ReasonWithin(length: Count, most: Count)

      case PairsRuled(unruled: Vector[Raw])

      case CheckId(asked: Vector[Raw])

      case AskedFinding(asked: Vector[Raw])

      case QuoteInArticle(quote: Raw)

      case CheckQuoted(shows: Shows)

      case CheckNoted

      case CheckGiven

      case KnownFinding(id: Raw)

      case FindingListed

      case Rejectable(id: Raw, why: Unrejectable)

      case RejectionReason(id: Raw)

      case RejectionCitekey(id: Raw, stated: Raw)

      case RejectionQuote(citekey: Raw)

      case WontFixId

      case SuchFinding

      case OnlyMinorDeclined(id: Raw)

      case GiveReason

      case PairAnswered(id: Raw, src: Raw, dst: Raw)

      case CritiquesDiscussed(cited: Vector[Raw], pairs: Vector[Discussed])

      case ClosedKept(line: Raw)

      case MajorDecided(id: Raw, decision: Decision)

      case EditMade(applied: Vector[Raw])

      case ChecklistEdge(pair: Raw, remedy: Remedy)

      case SetAsideNamed

      case MissingCritiqueOnly

      case FindingPair

      case ReasonsUnfiltered

      case StoredReason

      case FilterReturns

      case LeftOut

      case StillUnplaced(findings: Vector[Raw], left: Vector[Raw])

    enum Shows:
      case Fixed, StillThere

    enum Unrejectable:
      case MechanicalCheck, ReadersConfusion

    enum Decision:
      case ApplyOrReject, DeclineUnfiltered

    enum Remedy:
      case Unstated, ApplyOrReject

    final case class Discussed(pair: Raw, kinds: Vector[Raw])

  sealed trait Internal extends Problem

  object Internal:

    final case class Unexpected(id: Id, where: Where, exception: ExceptionName, reported: External.Reported)
        extends Internal

    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      def mint(): Id = Id(s"${java.util.UUID.randomUUID()}".take(8))

    type ExceptionName = ExceptionName.T
    object ExceptionName extends Newtype[String, Pure]:
      def of(thrown: Throwable): ExceptionName = ExceptionName(s"${thrown.getClass.getName}")

  /** A failure not classified yet: the text the code before the closed `Problem` wrote. Only the change that brings
    * every construction site over writes it; each later change replaces some with their cases, until none is left.
    */
  @tolerated(LintRule.ProblemField, "pending G60 (a problem's fields are newtypes or enums)")
  final case class Unclassified(text: Legacy.Text) extends Problem

  object Unclassified:
    @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
    def of(thrown: Throwable): Unclassified = Unclassified(Legacy.Text.of(thrown))

  sealed trait Stored extends Problem

  object Stored:

    final case class Unrecognised(text: Text) extends Stored

    type Text = Text.T
    object Text extends Newtype[String, Pure]

  final case class Relayed(sentence: Sentence) extends Problem

  def from(thrown: Throwable, where: Where, id: Internal.Id): Problem =
    Internal.Unexpected(id, where, Internal.ExceptionName.of(thrown), External.Reported.of(thrown))

  extension (problem: Problem)
    def group: Group = problem match
      case _: Invalid      => Group.Invalid
      case _: NotFound     => Group.NotFound
      case _: Conflict     => Group.Conflict
      case _: Refused      => Group.Refused
      case _: Upstream     => Group.Upstream
      case _: Io           => Group.Io
      case _: Config       => Group.Config
      case _: Plugin       => Group.Plugin
      case _: Run          => Group.Run
      case _: Content      => Group.Content
      case _: Internal     => Group.Internal
      case _: Unclassified => Group.Unclassified
      case _: Stored       => Group.Stored
      case _: Relayed      => Group.Relayed

    /** TEMPORARY (G60 step 1, counted by `G60fromString`): the words of an [[Unclassified]] problem as its site wrote
      * them, and the [[Text.sentence]] of any other case, for the code that still builds one problem's text into
      * another's until its slice. Goes with `Unclassified`.
      */
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def legacyText: String = problem match
      case Unclassified(text) => s"$text"
      case other              => Text.sentence(other)

    def isNotFound: Boolean = problem match
      case _: NotFound => true
      case _           => false

    def input: Problem = problem match
      case Io.Corrupt(format, where, damage) => Invalid.Unparsable(format, where, damage, Vector.empty)
      case other                             => other

    def answered: Option[Upstream.Status] = problem match
      case Upstream.Http(_, _, status, _, _)                   => Some(status)
      case Upstream.Challenged(_, _, status, _)                => Some(status)
      case Config.Setting(_, Config.Fault.Rejected(_, status)) => Some(status)
      case _                                                   => None

    def accessRefused: Boolean = answered.exists(_.refusesAccess)

    def within(field: Field): Problem = problem match
      case Invalid.Malformed(t, c, raw, at)   => Invalid.Malformed(t, c, raw, field +: at)
      case Invalid.Unknown(t, raw, known, at) => Invalid.Unknown(t, raw, known, field +: at)
      case Invalid.Unreadable(t, raw, eg, at) => Invalid.Unreadable(t, raw, eg, field +: at)
      case Invalid.Missing(f, at)             => Invalid.Missing(f, field +: at)
      case Invalid.Undeclared(f, ds, at)      => Invalid.Undeclared(f, ds, field +: at)
      case Invalid.Wrapped(t, raw, m, at)     => Invalid.Wrapped(t, raw, m, field +: at)
      case Invalid.StoredOn(t, i, o, at)      => Invalid.StoredOn(t, i, o, field +: at)
      case Invalid.Ambiguous(t, raw, n, at)   => Invalid.Ambiguous(t, raw, n, field +: at)
      case Invalid.Repeated(t, raw, at)       => Invalid.Repeated(t, raw, field +: at)
      case Invalid.Misplaced(f, under, at)    => Invalid.Misplaced(f, under, field +: at)
      case Invalid.OutOfRange(t, raw, b, at)  => Invalid.OutOfRange(t, raw, b, field +: at)
      case Invalid.Inverted(start, end, at)   => Invalid.Inverted(start, end, field +: at)
      case Invalid.OutOfTime(y, least, g, at) => Invalid.OutOfTime(y, least, g, field +: at)
      case Invalid.Unparsable(f, w, d, at)    => Invalid.Unparsable(f, w, d, field +: at)
      case Invalid.Inconsistent(fs, rule, at) => Invalid.Inconsistent(fs, rule, field +: at)
      case Invalid.Reference(form, at)        => Invalid.Reference(form, field +: at)
      case Invalid.Broken(rule, at)           => Invalid.Broken(rule, field +: at)
      case Upstream.Http(n, url, st, b, at)   => Upstream.Http(n, url, st, b, field +: at)
      case Upstream.Unreachable(n, u, r, at)  => Upstream.Unreachable(n, u, r, field +: at)
      case Upstream.Challenged(n, u, st, at)  => Upstream.Challenged(n, u, st, field +: at)
      case Upstream.Timeout(n, u, after, at)  => Upstream.Timeout(n, u, after, field +: at)
      case Upstream.BadReply(n, u, e, r, at)  => Upstream.BadReply(n, u, e, r, field +: at)
      case other                              => other

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def inside(where: Where): Problem = problem match
      case Content.Proposal(rule, at) => Content.Proposal(rule, Where(s"$where: $at"))
      case Content.Answer(rule)       => Content.Proposal(rule, where)
      case Io.Corrupt(format, at, d)  => Io.Corrupt(format, at.in(where), d)
      case other                      => other.within(Field(s"$where"))

  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  val examples: Vector[Problem] =
    val citekey = TypeName("Citekey")
    val core = Upstream.Name("core")
    val url = Upstream.Url("https://api.core.ac.uk/v3/search/works")
    val reported = External.Reported("java.io.IOException: connection reset")
    Vector(
      Invalid.Malformed(
        citekey,
        Constraint(
          Constraint.Name("Match[\"[a-z][a-z0-9_-]*\"]"),
          Constraint.Description("Should match [a-z][a-z0-9_-]*")
        ),
        Raw("Gimbutas 1956"),
        Vector(Field("edges"), Field("dst"))
      ),
      Invalid.Unknown.here(
        TypeName("Source.Status"),
        Raw("dubious"),
        Vector(Raw("current"), Raw("contested"))
      ),
      Invalid.Unreadable(
        TypeName("Year"),
        Raw("13oo BCE"),
        Vector(Raw("1300 BCE"), Raw("530 CE"), Raw("-1300")),
        Vector(Field("from"))
      ),
      Invalid.Missing.here(Field("rationale")),
      Invalid.Undeclared.here(Field("staus"), Vector(Field("status"), Field("tags"))),
      Invalid.Wrapped(
        TypeName("EventGeometry.Geojson"),
        Raw("Feature"),
        Field("geometry"),
        Vector(Field("geometry"))
      ),
      Invalid.StoredOn(
        TypeName("Edge"),
        Raw("'kristiansen2005' --refutes--> 'gimbutas1956'"),
        Raw("kristiansen2005"),
        Vector(Field("edges"), Field("add"))
      ),
      Invalid.Ambiguous(
        TypeName("Article.Edits.Anchor"),
        Raw("the Hittite texts"),
        Count(2L),
        Vector(Field("edits"), Field("0"))
      ),
      Invalid.Repeated(
        TypeName("Agents.ModelRef"),
        Raw("claude:opus"),
        Vector(Field("chain"))
      ),
      Invalid.Misplaced.here(Field("status"), Field("metadata")),
      Invalid.OutOfRange
        .here(TypeName("Latitude"), Raw("91"), Invalid.Bounds(Some(Raw("-90")), Some(Raw("90")))),
      Invalid.Inconsistent.here(NonEmptyVector.of(Field("lat"), Field("lon")), Invalid.Exclusion.Together),
      Invalid.Inverted(Invalid.Year(-900L), Invalid.Year(-1000L), Vector(Field("goal 'g'"))),
      Invalid.OutOfTime(
        Invalid.Year(6000L),
        Invalid.Year(-5000L),
        Invalid.Year(3000L),
        Vector(Field("source"), Field("period_start"))
      ),
      Invalid.Unparsable(
        Io.Format.Json,
        Where("LPF"),
        Io.Damage.Unreadable(External.Reported("expected '\"' or '}', offset: 0x00000002")),
        Vector.empty
      ),
      Invalid.Reference(Invalid.Form.EnvName(Raw("1PASSWORD")), Vector(Field("plugins"), Field("api-key"))),
      Invalid.Broken(
        Invalid.Rule.CronField(
          Raw("61 * * * *"),
          Invalid.CronPart.Minute,
          Invalid.CronFlaw.NotNumber(Raw("61"), Count(0L), Count(59L))
        ),
        Vector(Field("cron"))
      ),
      NotFound.Entity(citekey, Raw("anthony2007")),
      NotFound.Copy(Raw("doi:10.1017/S0003598X00000001"), Vector.empty),
      NotFound.Listed(TypeName("MergeRepo.MergeIdOrPrefix"), Raw("0193f1"), NotFound.Listing.Merges),
      NotFound.Name(Raw("pleiades_579885"), Raw("Knossos"), Raw("Cnossus"), Raw("la"), Vector(Raw("en"), Raw(""))),
      NotFound.SetByHand(Raw("pleiades_579885"), Raw("Knossos")),
      NotFound.Undownloaded(Raw("vector"), Raw("histmersion basemap fetch")),
      NotFound.Dangling(
        TypeName("Bundle.Kind.Source"),
        Raw("0193f1c4-7b2a-7c3e-9d41-5e6f7a8b9c0d"),
        Where("finding anthony2007#1"),
        NotFound.Scope.BundleOrHere
      ),
      Conflict.AlreadyExists(TypeName("Place.Id"), Raw("pleiades_579885")),
      Conflict.Renamed(citekey, Raw("anthony2006"), Raw("anthony2007")),
      Conflict.Aliased(TypeName("Place.Id"), Raw("pleiades_579885"), Raw("pleiades_579886")),
      Conflict.OldKey(citekey, Raw("anthony2006"), Raw("anthony2007"), Conflict.Action.Delete),
      Conflict.Collides(TypeName("Finding.Id"), Raw("anthony2007#1"), Raw("anthony2007")),
      Conflict.Claimed(TypeName("Place.Id"), Raw("local_zzn_arkona"), Conflict.Clash.OldKeyOf(Raw("local_arkona"))),
      Conflict.Stale(
        citekey,
        Raw("anthony2007"),
        Conflict.Stamp("2026-11-01T10:00:00Z"),
        Conflict.Stamp("2026-11-02T08:30:00Z")
      ),
      Conflict.WrongState(
        TypeName("Job.Id"),
        Raw("412"),
        Conflict.State("running"),
        Vector(Conflict.State("paused"), Conflict.State("failed"))
      ),
      Conflict.Busy(Conflict.Activity.Restore),
      Conflict.ServerHeld(Raw("histmersion-server mac.local:4242, connected since 2026-11-19T08:00:00Z")),
      Conflict.Undrained(NonEmptyVector.of(Raw("2 writes in flight"), Raw("agent runs: 1 running")), Count(60L)),
      Conflict.Referenced(
        TypeName("Place.Id"),
        Raw("pleiades_579885"),
        TypeName("Finding"),
        Count(3L)
      ),
      Conflict.Held(Where("source anthony2007"), Conflict.Hold.SameWork(Raw("anthony2006"), Raw("doi"))),
      Conflict.Referred(
        Raw("local_arkona"),
        Raw("Arkona"),
        NonEmptyVector.of(
          Conflict.Reference(Count(3L), Conflict.Referrer.Events),
          Conflict.Reference(Count(1L), Conflict.Referrer.ChildPlaces)
        )
      ),
      Conflict.Job(Raw("0193f1c4"), Conflict.State("queued"), Conflict.Control.NotStarted),
      Refused.Policy(Refused.Rule.OneStatement),
      Refused.Unauthenticated(Refused.Credential.ApiKey),
      Refused.Misdirected(Raw("rebound.example")),
      Refused.Disabled(Refused.Feature("events-gvp"), SettingKey("histmersion.events.gvp.enabled"), None, None),
      Refused.Space(
        Refused.Work.Gebco,
        Count(4_200_000_000L),
        Io.Path("/srv/histmersion/basemap"),
        Count(5_000_000_000L),
        Count(2_000_000_000L)
      ),
      Upstream.Http.here(core, url, Upstream.Status(429), External.ReplyExcerpt("{\"message\":\"rate limited\"}")),
      Upstream.Challenged.here(
        Upstream.Name("archive-org"),
        Upstream.Url("https://archive.org/download/x/x.pdf"),
        Upstream.Status(403)
      ),
      Upstream.Limited(Upstream.Name("claude"), Some(EpochMs(1762732800000L))),
      Upstream.Unasked(Relayed(Sentence("CORE asked to wait until 2025-11-10T00:00:00Z"))),
      Upstream.Unreachable.here(core, url, reported),
      Upstream.Offline(Upstream.Name("the provider"), Some(EpochMs(1762732800000L))),
      Upstream.Changed(Upstream.Name("the provider")),
      Upstream.Rebuilt(Upstream.Url("https://build.protomaps.com/20261101.pmtiles")),
      Upstream.Mislisted(
        Upstream.Url("https://build.protomaps.com/20261101.pmtiles"),
        Count(120_000_000_000L),
        Count(121_000_000_000L),
        Raw("20261101.pmtiles")
      ),
      Upstream.Timeout.here(core, url, Millis(30000L)),
      Upstream.Unanswered(
        Upstream.Name("Histmersion"),
        Upstream.Url("https://histmersion.example/api/queue/tasks"),
        External.Reported("java.io.IOException: connection reset")
      ),
      Upstream.CallFailed(
        Upstream.Name("anthropic:claude-opus"),
        Plugin.Said(Plugin.Id("hello-ai"), Plugin.Claim.Failed, External.PluginSaid("Claude API error: Overloaded"))
      ),
      Upstream.CallThrew(Upstream.Name("anthropic:claude-opus"), External.Reported("IOException: connection reset")),
      Upstream.Replied(Upstream.Name("codex exec"), External.Reported("stream disconnected before completion")),
      Upstream.McpServer(Raw("failed")),
      Upstream.BadReply
        .here(core, url, Upstream.Shape.Json, External.Reported("expected json value got '<html>' (line 1)")),
      Io.File(
        Io.Access.Read,
        Io.Path("/tmp/bundle.hmx"),
        External.Reported("java.nio.file.NoSuchFileException: /tmp/bundle.hmx")
      ),
      Io.Wrong(Io.Path("/srv/seed"), Io.Kind.Directory),
      Io.Absent(Io.Held.GazetteerSeed, Io.Path("/srv/histmersion/gazetteer"), Some(SettingKey("init.data-dir"))),
      Io.Extract(
        Raw("geonames"),
        Io.Pinning.Mismatch(
          Raw("2026-09"),
          Io.Path("/home/x/.cache/histmersion/gazetteer/geonames.lpf.gz"),
          Raw("ab12"),
          Raw("cd34")
        )
      ),
      Io.Oversize(Io.Path("whg-crete.json"), Count(612L), SettingKey("places.sources.max-lpf-mb")),
      Io.Hashed(Io.Path("/srv/originals/ab12.pdf"), Raw("ab12"), Raw("cd34")),
      Io.Corrupt(Io.Format.Png, Where("terrarium tile 3/4/2"), Io.Damage.Length(Count(1024L), Count(1000L))),
      Io.Process(
        Io.Tool("calibredb"),
        Io.Ending.Exited(Io.ExitCode(2), External.Stderr("calibredb: library is locked"))
      ),
      Io.Database(
        Io.DbOp.Migrate,
        External.Reported("org.postgresql.util.PSQLException: relation \"jobs\" does not exist")
      ),
      Io.Entry(
        Io.Format.Bundle,
        Io.Path("entities/sources.ndjson"),
        Io.Fault.Differs(Io.Measure.Lines, Raw("4"), Raw("3"))
      ),
      Config.Setting(SettingKey("histmersion.agents.providers.codex.command"), Config.Fault.Empty),
      Config.Unavailable(Config.Capability.Originals),
      Config.Cycle(NonEmptyVector.of(Config.Scope("db"), Config.Scope("lease"), Config.Scope("db"))),
      Config.Unbuilt(Config.Scope("pool"), NonEmptyVector.of(Config.Unavailable(Config.Capability.HotGraph))),
      Config.Unchanged(
        Config.Unbuilt(Config.Scope("pool"), NonEmptyVector.of(Config.Cycle(NonEmptyVector.of(Config.Scope("db")))))
      ),
      Config.Drained(Raw("pool (generation 3, 2 pinned)"), Config.Drain.InUse(Count(10L))),
      Config.ApiKeyLogin(Raw("api_key_helper")),
      Config.Exposed(Raw("0.0.0.0"), Raw("0.0.0.0/0"), Config.Exposure.Unlisted),
      Config.ProxyUndeclared(Raw("https://histmersion.example.edu")),
      Config.WildcardOverlap(Raw("0.0.0.0"), Raw("127.0.0.1")),
      Config.BindRepeated(Raw("::1"), Raw("[::1]")),
      Config.FloorsUnread(
        Config.FloorsFrom.Setting(SettingKey("agents.quota.claude-plan.floors")),
        NonEmptyVector.of(Invalid.Missing(Field("five_hour"), Vector.empty))
      ),
      Config.ReadAt(
        Io.Path("~/.config/histmersion/histmersion.conf"),
        Io.Path("/tmp/histmersion.conf.1234"),
        NonEmptyVector.of(Io.Wrong(Io.Path("/tmp/histmersion.conf.1234"), Io.Kind.File))
      ),
      Config.Unpriced(Run.Model("claude-opus-5-5"), Some(Config.Metered.ApiKey(Upstream.Name("claude-code")))),
      Config.Definition(
        Raw("agents/skeptic.md"),
        Config.Flaw.ToolsUnoffered(Vector(Raw("patch_source")), Vector(Raw("search"), Raw("get_source")))
      ),
      Plugin.Load(Plugin.Id("media-met"), Plugin.Fault.NullComponent),
      Plugin.Rejected(
        Plugin.Id("media-met"),
        Raw("248284"),
        Plugin.Refusal.NotOpen(Field("isPublicDomain"), Vector(Raw("false")))
      ),
      Plugin.Vault(Plugin.Id("keepassxc"), Plugin.Retrieval.Locked),
      Plugin.Dependency(
        Plugin.Id("doi-mirror-0.1.0.jar"),
        Raw("com.github.plokhotnyuk.jsoniter-scala:jsoniter-scala-core_3"),
        Raw("2.42.0"),
        Raw("2.41.5")
      ),
      Plugin.Said(
        Plugin.Id("gazetteer-awmc"),
        Plugin.Claim.Unavailable,
        External.PluginSaid("the AWMC server is in maintenance")
      ),
      Run.Paused(Run.PauseReason.Requested, Some(EpochMs(1762732800000L))),
      Run.Halted(Run.PauseCause.PlanQuota, Run.Skipped(Run.Skip.Cooling(EpochMs(1762732800000L)))),
      Run.Unstarted,
      Run.UploadUnheld,
      Run.NoModel(
        Run.Role("reviewer"),
        Run.Shortfall.Unusable,
        Vector(
          Run.PassedOver(
            Run.Model("claude-code:opus"),
            NonEmptyVector.of(Config.Unpriced(Run.Model("claude-code:opus"), None))
          ),
          Run.PassedOver(
            Run.Model("codex:gpt-6"),
            NonEmptyVector.of(Run.Skipped(Run.Skip.PlanOnly(Run.Role("reviewer"))))
          )
        )
      ),
      Run
        .PassedOver(Run.Model("local:qwen"), NonEmptyVector.of(Run.Skipped(Run.Skip.Cooling(EpochMs(1762732800000L))))),
      Run.Skipped(Run.Skip.Cooling(EpochMs(1762732800000L))),
      Run.Stopped(Run.Stop.Stalled(Count(4L), Count(31L), Count(3L))),
      Run.NotNow(Raw("0193f1c4"), Raw("done"), Run.Control.Resume),
      Run.AtStep(
        Run.Step("enrich"),
        Run.Failure.Failed(
          NonEmptyVector.of(Run.NoModel(Run.Role("enricher"), Run.Shortfall.Unassigned(Run.Asked.Call), Vector.empty))
        )
      ),
      Run.AtModel(
        Run.Model("hello-ai:echo"),
        NonEmptyVector.of(Refused.Policy(Refused.Rule.PlanOutsideLocal))
      ),
      Run.Failed(NonEmptyVector.of(NotFound.Entity(TypeName("com.histmersion.domain.library.Citekey"), Raw("x")))),
      Run.LimitReached(
        Upstream.Limited(Upstream.Name("claude-code"), Some(EpochMs(1762732800000L))),
        EpochMs(1762732800000L)
      ),
      Run.Needs(Run.Need.Text(Raw("anthony2007"))),
      Run.Interrupted,
      Run.Restored,
      Run.CutShort(Conflict.Activity.MergeApply),
      Run.Cancelled(Run.Actor.Person),
      Run.Draining(Some(EpochMs(1762732800000L))),
      Content.Finding(Content.Flaw.HandWrittenSourcesCited),
      Content.Proposal(Content.Requirement.TooManyClaims(Count(12L), Count(15L)), Where("claims")),
      Content.Answer(Content.Requirement.SummaryGiven),
      Content.NotProposed(Content.Answer(Content.Requirement.ProposedOnce(Raw("tin-trade")))),
      Content.Undecoded(
        Content.Decoding.Mismatch(Raw(".notes"), External.Reported("Got value '5' with wrong type, expecting string")),
        Some(External.Reported("iteration limit")),
        Some(External.ModelSaid("{\"notes\": 5}"))
      ),
      Internal.Unexpected(
        Internal.Id("3f2a9c1e"),
        Where("backup"),
        Internal.ExceptionName("java.lang.IllegalStateException"),
        External.Reported("java.lang.IllegalStateException: pg_dump vanished")
      ),
      Unclassified(Legacy.Text("cannot open the bundle")),
      Sentence("merge apply crashed: NullPointerException").kept,
      Relayed(Sentence("the server is reindexing"))
    )

  val variants: Vector[Problem] = Vector(
    Run.Stopped(Run.Stop.Silent(Count(4L), Count(31L), Count(1L), Count(3L))),
    Run.Stopped(Run.Stop.NoPipeline(Raw("enrich-everything"))),
    Run.Stopped(Run.Stop.PipelineChanged),
    Run.Stopped(Run.Stop.Reordered(Count(2L), Run.Step("extract"), Run.Step("enrich"))),
    Run.Stopped(
      Run.Stop.CheckpointUnread(Count(2L), Run.Step("extract"), External.Reported("missing required field 'claims'"))
    ),
    Run.Stopped(Run.Stop.Vanished),
    Run.Stopped(Run.Stop.Over(Run.Spending.Usd(Raw("$1.2000"), Raw("$1.00")))),
    Run.Stopped(Run.Stop.Over(Run.Spending.Tokens(Count(600001L), Count(600000L), Raw("0.1")))),
    Run.Stopped(Run.Stop.Over(Run.Spending.Capped(Run.Cap.Daily, Raw("5.0")))),
    Run.Stopped(Run.Stop.Over(Run.Spending.Capped(Run.Cap.Monthly, Raw("50.0")))),
    Run.Stopped(Run.Stop.MovedOn(Raw("0193f1c4"))),
    Run.Stopped(Run.Stop.Withdrawn),
    Run.Stopped(Run.Stop.Guard(Raw("the quota-guard mod ended the turn"))),
    Run.Stopped(Run.Stop.Unrecorded(Conflict.Activity.MergeApply)),
    Run.Needs(Run.Need.Body(Raw("yamnaya"))),
    Run.Needs(Run.Need.Login(Raw("'claude auth status' says not logged in"))),
    Run.Needs(Run.Need.Probe(Io.ExitCode(1), Some(External.Reported("Invalid API key")))),
    Run.AtStep(Run.Step("enrich"), Run.Failure.Unsettled(Count(16L))),
    Run.AtStep(
      Run.Step("enrich"),
      Run.Failure.ProviderDown(
        NonEmptyVector.of(
          Upstream.Timeout(
            Upstream.Name("anthropic"),
            Upstream.Url("https://api.anthropic.com/v1/messages"),
            Millis(600000L),
            Vector.empty
          )
        )
      )
    ),
    Run.AtStep(Run.Step("enrich"), Run.Failure.BudgetSpent),
    Run.AtStep(
      Run.Step("extract"),
      Run.Failure.NoValidAnswer(Count(3L), Vector(Content.Answer(Content.Requirement.StandIn)))
    ),
    Run.AtStep(
      Run.Step("extract"),
      Run.Failure.Declined(
        Vector(Content.Answer(Content.Requirement.StandIn), Content.Answer(Content.Requirement.SummaryGiven))
      )
    ),
    Run.AtStep(
      Run.Step("cold-reader-1"),
      Run.Failure
        .OutputCapped(Run.Model("claude-code:haiku"), Count(4096L), Count(4096L), Run.Ceiling.StepMaxTokens)
    ),
    Run.NoModel(
      Run.Role("enricher"),
      Run.Shortfall.Exhausted(
        Run.Floor.PlanOrAllowance,
        Run.Frees.At(
          EpochMs(1762732800000L),
          Run.Model("claude-code:sonnet"),
          Vector(Run.HeldPool(Raw("Claude plan"), Raw("claude-plan")))
        )
      ),
      Vector(
        Run.PassedOver(
          Run.Model("claude-code:sonnet"),
          NonEmptyVector.of(
            Run.Skipped(Run.Skip.BelowFloor(Raw("Claude plan"), Raw("5-hour window 3% left, floor 10%")))
          )
        )
      )
    ),
    Run.NoModel(Run.Role("skeptic"), Run.Shortfall.Unassigned(Run.Asked.Call), Vector.empty),
    Run.Skipped(Run.Skip.BelowFloor(Raw("ChatGPT plan"), Raw("weekly window 2% left, floor 5%"))),
    Run.Skipped(
      Run.Skip.BelowAllowance(
        NonEmptyVector.of(
          Run.Spent(Raw("5 usd/day"), Raw("4.9 USD"), Raw("0.5 USD")),
          Run.Spent(Raw("2M tokens/week"), Raw("1.9M"), Raw("0"))
        )
      )
    ),
    Run.Skipped(
      Run.Skip.AllowanceUnread(
        NonEmptyVector.of(
          Run.Unread(
            Raw("claude-code:*"),
            NonEmptyVector.of(
              Invalid.Unreadable.here(TypeName("ModelChains.Limit.Spec"), Raw("5 usd/fortnight"), Vector.empty)
            )
          )
        )
      )
    ),
    Run.Skipped(Run.Skip.PlanOnly(Run.Role("writer"))),
    Run.Skipped(Run.Skip.AllowanceReached(Run.Model("anthropic:claude-opus")))
  )

  given CanEqual[Problems, Problems] = CanEqual.canEqualAny

  private val one: TypeTest[Matchable, Problem] = summon[TypeTest[Matchable, Problem]]

  extension (problems: Problems)
    def fold[B](ifOne: Problem => B)(ifMany: NonEmptyVector[Problem] => B): B =
      NonEmptyVector.split(problems)(using one).fold(ifOne, ifMany)

    def toVector: Vector[Problem] = fold(Vector(_))(NonEmptyVector.toVector(_))

    def toNonEmpty: NonEmptyVector[Problem] = fold(NonEmptyVector.of(_))(identity)

    def ++(more: Problems): Problems = toNonEmpty.concat(more.toVector)

    def at(field: Field): Problems = fold(_.within(field))(_.map(_.within(field)))

    def exists(p: Problem => Boolean): Boolean = toVector.exists(p)

  extension [A](result: Either[Problems, A])
    def and[B](that: Either[Problems, B]): Either[Problems, (A, B)] = (result, that) match
      case (Right(a), Right(b)) => Right((a, b))
      case (Left(p), Right(_))  => Left(p)
      case (Right(_), Left(q))  => Left(q)
      case (Left(p), Left(q))   => Left(p ++ q)

  extension [A, B](checks: (Either[Problems, A], Either[Problems, B]))
    def allOrProblems: Either[Problems, (A, B)] = checks._1.and(checks._2)

  extension [A, B, C](checks: (Either[Problems, A], Either[Problems, B], Either[Problems, C]))
    def allOrProblems: Either[Problems, (A, B, C)] =
      (checks._1, checks._2).allOrProblems.and(checks._3).map { case ((a, b), c) => (a, b, c) }

  extension [A, B, C, D](checks: (Either[Problems, A], Either[Problems, B], Either[Problems, C], Either[Problems, D]))
    def allOrProblems: Either[Problems, (A, B, C, D)] =
      (checks._1, checks._2, checks._3).allOrProblems.and(checks._4).map { case ((a, b, c), d) => (a, b, c, d) }

  extension [A, B, C, D, E](
      checks: (Either[Problems, A], Either[Problems, B], Either[Problems, C], Either[Problems, D], Either[Problems, E])
  )
    def allOrProblems: Either[Problems, (A, B, C, D, E)] =
      (checks._1, checks._2, checks._3, checks._4).allOrProblems.and(checks._5).map { case ((a, b, c, d), e) =>
        (a, b, c, d, e)
      }

  extension [A, B, C, D, E, F](
      checks: (
          Either[Problems, A],
          Either[Problems, B],
          Either[Problems, C],
          Either[Problems, D],
          Either[Problems, E],
          Either[Problems, F]
      )
  )
    def allOrProblems: Either[Problems, (A, B, C, D, E, F)] =
      (checks._1, checks._2, checks._3, checks._4, checks._5).allOrProblems.and(checks._6).map {
        case ((a, b, c, d, e), f) => (a, b, c, d, e, f)
      }

  extension [A, B, C, D, E, F, G](
      checks: (
          Either[Problems, A],
          Either[Problems, B],
          Either[Problems, C],
          Either[Problems, D],
          Either[Problems, E],
          Either[Problems, F],
          Either[Problems, G]
      )
  )
    def allOrProblems: Either[Problems, (A, B, C, D, E, F, G)] =
      (checks._1, checks._2, checks._3, checks._4, checks._5, checks._6).allOrProblems.and(checks._7).map {
        case ((a, b, c, d, e, f), g) => (a, b, c, d, e, f, g)
      }

  extension [A, B, C, D, E, F, G, H](
      checks: (
          Either[Problems, A],
          Either[Problems, B],
          Either[Problems, C],
          Either[Problems, D],
          Either[Problems, E],
          Either[Problems, F],
          Either[Problems, G],
          Either[Problems, H]
      )
  )
    def allOrProblems: Either[Problems, (A, B, C, D, E, F, G, H)] =
      (checks._1, checks._2, checks._3, checks._4, checks._5, checks._6, checks._7).allOrProblems.and(checks._8).map {
        case ((a, b, c, d, e, f, g), h) => (a, b, c, d, e, f, g, h)
      }
