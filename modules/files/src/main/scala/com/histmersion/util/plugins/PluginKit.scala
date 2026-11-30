package com.histmersion
package util.plugins
import com.histmersion.util.json.RawJson
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.json.RawJson.*
import com.histmersion.api.json.NewtypeCodecs.given

import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.{External, Problem}

import com.histmersion.api.given
import com.histmersion.api.json.NewtypeCodecs.given

import com.histmersion.util.json.JsonCodec

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import com.histmersion.api.plugins.{PluginDescription, PluginFile, PluginJar, PluginSet}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.string.Match
import com.histmersion.api.automation.ProviderKind
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.FileSystem, "pending G23 (files only through util.storage)")
@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
object PluginKit:

  extension (id: PluginDescription.Id)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def isEmpty: Boolean = id.value.isEmpty
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def nonEmpty: Boolean = id.value.nonEmpty

  private def hex(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).map(b => f"$b%02x").mkString

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sha256Hex(bytes: Array[Byte]): Sha256 = Sha256.applyUnsafe(hex(bytes))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def digest(entries: List[(PluginJar.File, com.histmersion.api.Sha256)]): PluginSet.Digest =
    PluginSet.Digest(hex(entries.sortBy(_._1.value).map((n, h) => s"$n $h\n").mkString.getBytes(UTF_8)))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def pluginSet(
      jars: List[PluginJar],
      spiVersion: PluginSet.SpiVersion,
      mode: PluginSet.Mode,
      kit: Option[PluginSet.Kit],
      linkedAt: Option[PluginSet.LinkedAt],
      dependencies: List[(PluginFile.File, com.histmersion.api.Sha256)] = Nil
  ): PluginSet =
    PluginSet(
      digest(jars.map(j => j.file -> j.sha256)),
      spiVersion,
      jars.sortBy(_.file.value),
      mode,
      kit,
      linkedAt,
      Some(dependencies.sortBy(_._1.value).map(PluginFile.apply))
    )

  def parseSet(text: String): Either[Problem, PluginSet] =
    RawJson.decode[PluginSet](text).left.map(e => unreadable("plugin-set.json", s"$e"))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def renderSet(s: PluginSet): String = s.asJson.withoutNulls.spaces2

  def parseJars(text: String): Either[Problem, List[PluginJar]] =
    RawJson
      .decode[List[PluginJar]](text)
      .left
      .map(e => unreadable("the plugin description", s"$e"))

  private def unreadable(where: String, reported: String): Problem =
    Problem.Io.Corrupt(
      Problem.Io.Format.Json,
      Problem.Where(s"$where"),
      Problem.Io.Damage.Unreadable(External.Reported.of(reported))
    )

  def renderJars(js: List[PluginJar]): String = js.asJson.withoutNulls.spaces2

  def listedProblems(text: String, where: String): Either[Problem, Option[String]] =
    RawJson.parse(text).left.map(e => unreadable(where, s"$e")).map { json =>
      val listed = withListedErrors(json, underPlugins = false)
      Option.unless(listed.noSpaces == json.noSpaces)(listed.spaces2)
    }

  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def withListedErrors(json: Json, underPlugins: Boolean): Json =
    json.arrayOrObject(
      json,
      elements => Json.Arr(elements.map(withListedErrors(_, underPlugins))),
      obj =>
        Json.fromFields(obj.toList.map {
          case ("error", bare) if underPlugins && bare.asArray.isEmpty && bare.noSpaces != "null" =>
            "error" -> Json.Arr(Vector(bare))
          case ("plugins", plugins) =>
            "plugins" -> plugins.mapArray(_.map(withListedErrors(_, underPlugins = true)))
          case (key, value) => key -> withListedErrors(value, underPlugins = false)
        })
    )

  enum Verdict:
    case UpToDate

    case RelinkNeeded

    case RestartNeeded

    case Unknown

  final case class SetStatus(
      dirDigest: PluginSet.Digest,
      installed: Option[PluginSet],
      running: Option[PluginSet],
      added: List[PluginJar.File],
      removed: List[PluginJar.File],
      changed: List[PluginJar.File],
      verdict: Verdict
  )

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def status(
      dir: List[(PluginJar.File, com.histmersion.api.Sha256)],
      installed: Option[PluginSet],
      running: Option[PluginSet],
      serverAnswered: Boolean,
      dependencies: List[(PluginFile.File, com.histmersion.api.Sha256)] = Nil
  ): SetStatus =
    val dirDigest = digest(dir)
    val linkedDeps = installed.flatMap(_.dependencies).map(_.map(f => f.file -> f.sha256).toMap)
    val linked =
      installed.map(_.jars.map(j => j.file -> j.sha256).toMap).getOrElse(Map.empty) ++ linkedDeps.getOrElse(Map.empty)
    val now = dir.toMap ++ (if linkedDeps.isDefined then dependencies.toMap else Map.empty)
    val added = now.keys.filterNot(linked.contains).toList.sorted
    val removed = linked.keys.filterNot(now.contains).toList.sorted
    val changed = now.collect { case (f, h) if linked.get(f).exists(_ != h) => f }.toList.sorted
    val depsMoved = linkedDeps.exists(_ != dependencies.toMap)
    val runningDigest =
      if serverAnswered then Some(running.fold(PluginSet.Digest(PluginSet.EmptyDigest))(_.digest)) else None
    val verdict = installed match
      case None                                           => Verdict.Unknown
      case Some(i) if i.digest != dirDigest || depsMoved  => Verdict.RelinkNeeded
      case Some(i) if runningDigest.exists(_ != i.digest) => Verdict.RestartNeeded
      case Some(_)                                        => Verdict.UpToDate
    SetStatus(dirDigest, installed, running, added, removed, changed, verdict)

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def statusLines(s: SetStatus, serverAnswered: Boolean): List[String] =
    def short(d: PluginSet.Digest) = d.value.take(12) + "…"
    val verdict = s.verdict match
      case Verdict.UpToDate     => "up to date: the binary holds exactly the plugins in the directory"
      case Verdict.RelinkNeeded =>
        "REBUILD NEEDED: the plugins directory (its jars, POMs or lib/) changed since the binary was linked — run `histmersion plugin rebuild`"
      case Verdict.RestartNeeded => "RESTART NEEDED: the installed binary is not the one running — restart the service"
      case Verdict.Unknown       =>
        "UNKNOWN: no record of what the installed binary was linked with — run `histmersion plugin rebuild`"
    List(
      s"- plugins directory: digest ${short(s.dirDigest)}",
      s"- installed binary: ${s.installed.fold("no plugin-set record")(i =>
          s"digest ${short(i.digest)} (${i.mode}" +
            i.linkedAt.fold(")")(t => s", linked $t)")
        )}",
      s"- running server: ${if !serverAnswered then "did not answer" else PluginSet.describe(s.running)}"
    ) ++ s.added.map(f => s"  - added since the link: $f") ++ s.removed.map(f => s"  - removed since the link: $f") ++
      s.changed.map(f => s"  - changed since the link: $f") :+ s"- verdict: $verdict"

  final case class Coordinates(group: Coordinates.Group, artifact: Coordinates.Artifact, version: Coordinates.Version):
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def path: String = s"${group.value.replace('.', '/')}/$artifact/$version/$artifact-$version"
    def jarUrl(repo: String): String = s"${repo.stripSuffix("/")}/$path.jar"
    def pomUrl(repo: String): String = s"${repo.stripSuffix("/")}/$path.pom"
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    override def toString: String = s"$group:$artifact:$version"

  object Coordinates:
    type Group = Group.T
    object Group extends Newtype[String, Pure]
    type Artifact = Artifact.T
    object Artifact extends Newtype[String, Pure]
    type Version = Version.T
    object Version extends Newtype[String, Pure]

    type Written = Written.T
    object Written extends Newtype[String, Match["[A-Za-z0-9_.\\-+]+::?[A-Za-z0-9_.\\-+]+:[A-Za-z0-9_.\\-+]+"]]

  private val Part = "[A-Za-z0-9_.\\-+]+"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parseCoordinates(s: String): Either[Problem, Coordinates] =
    val scala3 = s"($Part)::($Part):($Part)".r
    val plain = s"($Part):($Part):($Part)".r
    s.trim match
      case scala3(g, a, v) =>
        Right(Coordinates(Coordinates.Group(g), Coordinates.Artifact(s"${a}_3"), Coordinates.Version(v)))
      case plain(g, a, v) => Right(Coordinates(Coordinates.Group(g), Coordinates.Artifact(a), Coordinates.Version(v)))
      case other          => Left(Problem.Invalid.malformed(Coordinates.Written.refused(other)))

  enum Origin:
    case File(path: Origin.File.Path)
    case Url(url: Origin.Url.Value)
    case Maven(coordinates: Coordinates)

  object Origin:
    object File:
      type Path = Path.T
      object Path extends Newtype[String, Pure]
    object Url:
      type Value = Value.T
      object Value extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def origin(arg: String, exists: String => Boolean): Either[Problem, Origin] =
    val a = arg.trim
    if a.startsWith("https://") || a.startsWith("http://") then Right(Origin.Url(Origin.Url.Value(a)))
    else if exists(a) || a.endsWith(".jar") || a.contains("/") then Right(Origin.File(Origin.File.Path(a)))
    else parseCoordinates(a).map(Origin.Maven(_))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def jarName(plugins: List[PluginDescription], fallback: String): PluginJar.File =
    def clean(s: String) = PluginJar.File(s.replaceAll("[^A-Za-z0-9._+\\-]", "_"))
    plugins match
      case List(p) if p.id.nonEmpty => clean(s"${p.id}-${p.version}.jar")
      case _                        => clean(if fallback.endsWith(".jar") then fallback else s"$fallback.jar")

  def isLoopback(url: String): Boolean =
    scala.util
      .Try(Option(URI(url.trim).getHost))
      .toOption
      .flatten
      .map(_.toLowerCase(java.util.Locale.ROOT).stripPrefix("[").stripSuffix("]"))
      .exists(h => h == "localhost" || h == "::1" || h == "0:0:0:0:0:0:0:1" || h.startsWith("127."))

  final case class Installed(
      file: Installed.File,
      sha256: Installed.Sha256,
      source: Installed.Source,
      addedAt: Installed.AddedAt,
      plugins: List[PluginDescription] = Nil,
      signer: Option[Installed.Signer] = None
  ) derives JsonCodec

  object Installed:
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    type File = PluginJar.File
    val File: ProviderKind.Plugin.FilePath.type = PluginJar.File
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
    type Sha256 = com.histmersion.Sha256
    @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
    val Sha256: com.histmersion.Sha256.type = com.histmersion.Sha256
    type Source = Source.T
    object Source extends Newtype[String, Pure]
    type AddedAt = AddedAt.T
    object AddedAt extends Newtype[String, Pure]
    type Signer = Signer.T
    object Signer extends Newtype[String, Pure]

  final case class Index(jars: List[Installed] = Nil) derives JsonCodec:
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def put(i: Installed): Index = Index((jars.filterNot(_.file == i.file) :+ i).sortBy(_.file.value))
    def drop(file: Installed.File): Index = Index(jars.filterNot(_.file == file))

    def pinnedSigner(id: PluginDescription.Id): Option[Installed.Signer] =
      jars.find(j => j.plugins.exists(_.id == id) && j.signer.nonEmpty).flatMap(_.signer)

  def parseIndex(text: String): Either[Problem, Index] =
    RawJson.decode[Index](text).left.map(e => unreadable("the plugins index", s"$e"))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def renderIndex(i: Index): String = i.asJson.withoutNulls.spaces2

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def idsOf(file: Installed.File, index: Index): List[PluginDescription.Id] =
    index.jars
      .find(_.file == file)
      .map(_.plugins.map(_.id))
      .filter(_.nonEmpty)
      .getOrElse(List(PluginDescription.Id(file.value.stripSuffix(".jar").replaceAll("-[0-9].*$", ""))))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def checkSigner(ids: List[PluginDescription.Id], seen: Installed.Signer, index: Index): Either[Problem, Unit] =
    ids.flatMap(id => index.pinnedSigner(id).filter(_ != seen).map(id -> _)) match
      case Nil               => Right(())
      case (id, pinned) :: _ =>
        Left(
          Problem.Plugin.Load(
            Problem.Plugin.Id(s"$id"),
            Problem.Plugin.Fault.SignerChanged(Problem.Plugin.Signer(s"$pinned"), Problem.Plugin.Signer(s"$seen"))
          )
        )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def refusals(
      jar: PluginJar,
      spiVersion: PluginSet.SpiVersion,
      taken: Map[PluginDescription.Id, String]
  ): List[Problem] =
    val file = Problem.Plugin.Id(s"${jar.file}")
    val none =
      if jar.plugins.isEmpty then List(Problem.Plugin.Load(file, Problem.Plugin.Fault.NoProvider)) else Nil
    none ++ jar.plugins.flatMap { p =>
      if p.id.isEmpty then
        p.error
          .fold(List(Problem.Plugin.Load(file, Problem.Plugin.Fault.BadDescriptor)))(NonEmptyVector.toVector(_).toList)
      else
        val id = Problem.Plugin.Id(s"${p.id}")
        val spi = Option
          .when(p.spiVersion != spiVersion)(
            Problem.Plugin
              .Load(id, Problem.Plugin.Fault.SpiMismatch(Problem.Raw(s"${p.spiVersion}"), Problem.Raw(s"$spiVersion")))
          )
          .toList
        val clash =
          taken.get(p.id).map(o => Problem.Plugin.Load(id, Problem.Plugin.Fault.Taken(Problem.Raw(s"$o")))).toList
        spi ++ clash
    }

  final case class KitFile(file: KitFile.File, sha256: KitFile.Sha256) derives JsonCodec

  object KitFile:
    type File = File.T
    object File extends Newtype[String, Pure]
    @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
    @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
    type Sha256 = com.histmersion.Sha256
    @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
    val Sha256: com.histmersion.Sha256.type = com.histmersion.Sha256

  final case class KitManifest(
      format: KitManifest.Format,
      version: KitManifest.Version,
      commit: Option[KitManifest.Commit],
      graalvm: KitManifest.Graalvm,
      spiVersion: PluginSet.SpiVersion,
      mainClass: KitManifest.MainClass,
      files: List[KitFile]
  ) derives JsonCodec:
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def label: String = s"$version${commit.fold("")(c => s" ($c)")}"

  object KitManifest:
    type Format = Format.T
    object Format extends Newtype[Int, Pure]
    type Version = Version.T
    object Version extends Newtype[String, Pure]
    type Commit = Commit.T
    object Commit extends Newtype[String, Pure]
    type Graalvm = Graalvm.T
    object Graalvm extends Newtype[String, Pure]
    type MainClass = MainClass.T
    object MainClass extends Newtype[String, Pure]

  val KitFormat: KitManifest.Format = KitManifest.Format(1)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parseKit(text: String): Either[Problem, KitManifest] =
    RawJson
      .decode[KitManifest](text)
      .left
      .map(e => unreadable("kit.json", s"$e"))
      .flatMap(k =>
        Either.cond(
          k.format <= KitFormat,
          k,
          Problem.Io.Corrupt(
            Problem.Io.Format.Json,
            Problem.Where("kit.json"),
            Problem.Io.Damage.Newer(Problem.Raw(s"${k.format}"), Problem.Raw(s"$KitFormat"))
          )
        )
      )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def renderKit(k: KitManifest): String = k.asJson.withoutNulls.spaces2

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sha256sums(files: List[KitFile]): String =
    files.sortBy(_.file.value).map(f => s"${f.sha256}  ${f.file}\n").mkString

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parseSha256sums(text: String): Either[Problem, List[KitFile]] =
    val line = "([0-9a-f]{64}) [ *](.+)".r
    text.linesIterator.zipWithIndex
      .filter(_._1.trim.nonEmpty)
      .toList
      .foldLeft[Either[Problem, List[KitFile]]](Right(Nil)) {
        case (Right(acc), (line(h, f), _)) => Right(acc :+ KitFile(KitFile.File(f), KitFile.Sha256.applyUnsafe(h)))
        case (Right(_), (_, i))            =>
          Left(
            Problem.Io.Corrupt(
              Problem.Io.Format.Text,
              Problem.Where(s"SHA256SUMS line ${i + 1}"),
              Problem.Io.Damage.Undecodable
            )
          )
        case (left, _) => left
      }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def verifyKit(expected: List[KitFile], actual: Map[KitFile.File, KitFile.Sha256]): List[Problem] =
    val want = expected.map(f => f.file -> f.sha256).toMap
    val missing =
      want.keys
        .filterNot(actual.contains)
        .toList
        .sorted
        .map(f => Problem.Io.Wrong(Problem.Io.Path(s"$f"), Problem.Io.Kind.Present))
    val changed =
      want
        .collect { case (f, h) if actual.get(f).exists(_ != h) => f }
        .toList
        .sorted
        .map(f => Problem.Io.Corrupt(Problem.Io.Format.Kit, Problem.Where(s"$f"), Problem.Io.Damage.Checksum))
    val extra = actual.keys
      .filterNot(want.contains)
      .toList
      .sorted
      .map(f => Problem.Io.Wrong(Problem.Io.Path(s"$f"), Problem.Io.Kind.Listed))
    missing ++ changed ++ extra
