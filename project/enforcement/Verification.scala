package histmersion.enforcement

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale

import scala.sys.process.{Process, ProcessLogger}
import scala.util.{Failure, Success}

import sbt.*
import sbt.Keys.*
import sjsonnew.shaded.scalajson.ast.unsafe.{JArray, JNumber, JObject, JString, JValue}
import sjsonnew.support.scalajson.unsafe.Parser

object Verification {
  object Pins {
    val stainless: String = "0.11.2"
    val forkCompiler: String = "3.10.1-RC1-bin-20260903-e1f9361-NIGHTLY"
    val librarySourcesSha256: String = "29ab916e1ad741b259874fa91a86b739a8fa544e3620abc0538454a6afd656ba"
  }

  val libraryProjectId: String = "stainless-library"
  val excludedLibraryDirectories: Seq[String] = Seq("io", "util")
  val qualifiedTypeAlias: String = "type UInt31 = {v: BigInt with 0 <= v && v <= IntMaxValue}"
  val canaryDirectory: String = "verify"
  val freshProperty: String = "histmersion.verify.fresh"

  val StainlessTool: Configuration = config("stainless-tool").hide
  val StainlessSources: Configuration = config("stainless-sources").hide

  val verify = taskKey[Unit]("M-VERIFY: proves the verified part with Stainless; fails unless every condition is valid")
  val verifiedSources = taskKey[Seq[File]]("the sources a verified part's proof reads: its own and its lower parts'")
  val verifyCanaries = taskKey[Unit]("runs every Stainless canary and fails unless each fails with its verdict")

  object Conf {
    val timeoutSeconds: Int = 60
    val canaryTimeoutSeconds: Int = 2
    val z3MillionsOfResourceUnits: Int = 50

    def text(timeoutSeconds: Int): String =
      Seq(
        s"timeout = $timeoutSeconds",
        "solvers = \"nativez3\"",
        "check-measures = yes",
        "infer-measures = yes",
        "sat-precond = all"
      ).mkString("", "\n", "\n")
  }

  final case class Condition(function: String, kind: String, status: String, reason: Option[String], position: String)

  enum Outcome {
    case Proved(conditions: Int)
    case Refuted(failures: Seq[Condition])
    case NotExtracted(exitCode: Int, log: Seq[String])
  }

  val passingStatuses: Set[String] = Set("Valid", "ValidFromCache", "Trivial")

  def conditions(report: String): Either[String, Seq[Condition]] =
    Parser.parseFromString(report) match {
      case Failure(error) => Left(s"the Stainless report is not JSON: ${error.getMessage}")
      case Success(json)  =>
        field(json, "stainless") match {
          case Some(JArray(components)) =>
            Right(components.toSeq.flatMap {
              case JArray(Array(JString("verification"), JArray(parts))) =>
                parts.headOption.toSeq.flatMap {
                  case JArray(records) => records.toSeq.map(condition)
                  case _               => Seq.empty
                }
              case _ => Seq.empty
            })
          case _ => Left("the Stainless report has no \"stainless\" array")
        }
    }

  private def field(json: JValue, name: String): Option[JValue] = json match {
    case JObject(fields) => fields.find(_.field == name).map(_.value)
    case _               => None
  }

  private def text(json: Option[JValue]): Option[String] = json.collect { case JString(value) => value }

  private def condition(record: JValue): Condition = {
    val status = field(record, "status")
    val statusName = status.collect { case JObject(fields) if fields.nonEmpty => fields.head.field }.getOrElse("?")
    val reason = status.flatMap(s => field(s, statusName)).flatMap(s => text(field(s, "reason")))
    val begin = field(record, "pos").flatMap(p => field(p, "begin"))
    val position = begin
      .map(b =>
        s"${text(begin.flatMap(field(_, "file"))).getOrElse("?")}:${field(b, "line").collect { case JNumber(line) => line }.getOrElse("?")}"
      )
      .getOrElse("?")
    Condition(
      text(field(record, "id").flatMap(field(_, "name"))).getOrElse("?"),
      text(field(record, "kind")).getOrElse("?"),
      statusName,
      reason,
      position
    )
  }

  def outcome(exitCode: Int, report: Option[String], log: Seq[String]): Outcome =
    report.map(conditions) match {
      case Some(Right(found)) if found.nonEmpty =>
        val failures = found.filterNot(c => passingStatuses(c.status))
        if failures.isEmpty && exitCode == 0 then Outcome.Proved(found.size)
        else if failures.isEmpty then Outcome.NotExtracted(exitCode, log)
        else Outcome.Refuted(failures)
      case Some(Left(problem)) => Outcome.NotExtracted(exitCode, problem +: log)
      case _                   => Outcome.NotExtracted(exitCode, log)
    }

  def describe(outcome: Outcome): String = outcome match {
    case Outcome.Proved(count)     => s"proved: $count verification conditions valid"
    case Outcome.Refuted(failures) =>
      failures
        .map(c =>
          s"  ${c.position} ${c.function}: ${c.kind} is ${c.status}${c.reason.map(r => s" ($r)").getOrElse("")}"
        )
        .mkString("[M-VERIFY] not proved (rewrite/design/verification.md §6):\n", "\n", "")
    case Outcome.NotExtracted(exitCode, log) =>
      log.takeRight(30).mkString(s"[M-VERIFY] Stainless did not verify (exit $exitCode):\n", "\n", "")
  }

  enum Expectation(val id: String, val matches: Outcome => Boolean) {
    case Postcondition extends Expectation("V-POSTCONDITION", refutedBy(_ == "postcondition"))
    case Precondition extends Expectation("V-PRECONDITION", refutedBy(_.startsWith("precond.")))
    case Overflow extends Expectation("V-OVERFLOW", refutedBy(_.contains("overflow")))
    case Timeout extends Expectation("V-TIMEOUT", inconclusiveFor(_.contains("timeout")))
    case ResourceLimit extends Expectation("V-RESOURCE-LIMIT", inconclusiveFor(_.contains("resource limit")))
    case MeasureMissing extends Expectation("V-MEASURE-MISSING", refutedBy(_ == "measure missing"))
    case MeasureDecreases extends Expectation("V-MEASURE-DECREASES", refutedBy(_ == "measure decreases"))
    case Vacuous extends Expectation("V-VACUOUS", refutedBy(_ == "precondition satisfiability"))
    case Extraction
        extends Expectation(
          "V-EXTRACTION",
          {
            case Outcome.NotExtracted(code, _) => code != 0
            case _                             => false
          }
        )
  }

  private def inconclusiveFor(reason: String => Boolean): Outcome => Boolean = {
    case Outcome.Refuted(failures) =>
      failures.exists(c => c.status == "Inconclusive" && c.reason.exists(r => reason(r.toLowerCase(Locale.ROOT))))
    case _ => false
  }

  def canaryLimits(id: String): (Int, Option[Int]) =
    if id == Expectation.Timeout.id then (Conf.canaryTimeoutSeconds, None)
    else if id == Expectation.ResourceLimit.id then (Conf.timeoutSeconds, Some(Conf.z3MillionsOfResourceUnits))
    else (Conf.canaryTimeoutSeconds, Some(Conf.z3MillionsOfResourceUnits))

  private def refutedBy(kind: String => Boolean): Outcome => Boolean = {
    case Outcome.Refuted(failures) => failures.exists(c => c.status == "Invalid" && kind(c.kind))
    case _                         => false
  }

  def canaryProblems(found: Map[String, Outcome]): Seq[String] = {
    val expected = Expectation.values.map(e => e.id -> e).toMap
    val missing = expected.keySet.diff(found.keySet).toSeq.sorted.map(id => s"[M-CANARY] $id has no Stainless canary")
    val unknown = found.keySet.diff(expected.keySet).toSeq.sorted.map(id => s"[M-CANARY] canary $id names no verdict")
    val wrong = found.toSeq.sortBy(_._1).collect {
      case (id, result) if expected.get(id).exists(e => !e.matches(result)) =>
        s"[M-CANARY] $id did not fail as expected: ${describe(result)}"
    }
    missing ++ unknown ++ wrong
  }

  def strayCaches(root: File): Seq[File] = {
    def loop(pending: List[File], found: List[File]): List[File] = pending match {
      case Nil                                                => found
      case head :: tail if head.getName == ".stainless-cache" => loop(tail, head :: found)
      case head :: tail if head.getName == "target"           => loop(tail, found)
      case head :: tail if head.getName == ".git"             => loop(tail, found)
      case head :: tail if head.isDirectory => loop(IO.listFiles(head).toList.filter(_.isDirectory) ++ tail, found)
      case _ :: tail                        => loop(tail, found)
    }
    loop(List(root), Nil)
  }

  def sha256(file: File): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(Files.readAllBytes(file.toPath))
      .map(b => f"${b & 0xff}%02x")
      .mkString

  private val provedInputs = java.util.concurrent.ConcurrentHashMap.newKeySet[String]()

  def proofInputs(part: String, sources: Seq[File], confText: String, cache: Boolean): String = {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(s"$part\n$cache\n$confText".getBytes(StandardCharsets.UTF_8))
    sources.sortBy(_.getAbsolutePath).foreach { source =>
      digest.update(source.getAbsolutePath.getBytes(StandardCharsets.UTF_8))
      digest.update(Files.readAllBytes(source.toPath))
    }
    digest.digest().map(b => f"${b & 0xff}%02x").mkString
  }

  private def stainless(
      javaBinary: File,
      toolClasspath: Seq[File],
      sources: Seq[File],
      workDirectory: File,
      confText: String,
      resourceLimit: Option[Int],
      cache: Boolean,
      log: Logger
  ): Outcome = {
    IO.createDirectory(workDirectory)
    val conf = workDirectory / "stainless.conf"
    val report = workDirectory / "report.json"
    IO.write(conf, confText)
    IO.delete(report)
    val command = Seq(javaBinary.getAbsolutePath) ++ LocalLimits.stainlessHeap(sys.env) ++ Seq(
      s"-Dz3.nativeCacheDir=${(workDirectory / "z3").getAbsolutePath}",
      "-cp",
      toolClasspath.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator),
      "stainless.Main",
      s"--config-file=${conf.getAbsolutePath}",
      s"--json=${report.getAbsolutePath}"
    ) ++ resourceLimit.map(limit => s"--z3-rlimit=$limit") ++ Seq(
      s"--vc-cache=$cache",
      s"--cache-dir=${(workDirectory / "cache").getAbsolutePath}"
    ) ++ sources.map(_.getAbsolutePath)
    val lines = Vector.newBuilder[String]
    val exitCode = Process(command, workDirectory).!(ProcessLogger(line => lines += line, line => lines += line))
    val reportText = Option.when(report.isFile)(IO.read(report, StandardCharsets.UTF_8))
    val result = outcome(exitCode, reportText, lines.result())
    log.debug(lines.result().mkString("\n"))
    result
  }

  private def javaExecutable: Def.Initialize[File] = Def.setting {
    javaHome.value.getOrElse(file(sys.props("java.home"))) / "bin" / "java"
  }

  private def toolClasspath: Def.Initialize[Task[Seq[File]]] = Def.task {
    update.value.select(configurationFilter(StainlessTool.name)).distinct
  }

  val toolSettings: Seq[Setting[?]] = Seq(
    ivyConfigurations += StainlessTool,
    libraryDependencies ++= Seq(
      "ch.epfl.lara" % "scala3-compiler_3" % Pins.forkCompiler % StainlessTool,
      "ch.epfl.lara" % s"stainless-dotty-plugin_${Pins.forkCompiler}" % Pins.stainless % StainlessTool,
      "ch.epfl.lara" % "stainless-library_3" % Pins.stainless % StainlessTool
    )
  )

  val librarySettings: Seq[Setting[?]] = Seq(
    ivyConfigurations += StainlessSources,
    libraryDependencies += ("ch.epfl.lara" % "stainless-library_3" % Pins.stainless % StainlessSources)
      .classifier("sources")
      .intransitive(),
    Compile / sourceGenerators += Def.task {
      val jars = update.value.select(configurationFilter(StainlessSources.name))
      jars.foreach { jar =>
        val actual = sha256(jar)
        if actual != Pins.librarySourcesSha256 then
          throw new MessageOnlyException(
            s"[M-VERIFY] ${jar.getName} has SHA-256 $actual, pinned ${Pins.librarySourcesSha256} (rewrite/enforcement.md §8)"
          )
      }
      val out = (Compile / sourceManaged).value / "stainless"
      IO.delete(out)
      val unpacked = jars.flatMap(jar => IO.unzip(jar, out, (name: String) => name.endsWith(".scala"))).toSeq
      val excluded = excludedLibraryDirectories.map(d => (out / d).toPath)
      val kept = unpacked.filterNot(f => excluded.exists(f.toPath.startsWith))
      unpacked.filterNot(kept.contains).foreach(IO.delete)
      kept.foreach { source =>
        val text = IO.read(source)
        if text.contains(qualifiedTypeAlias) then IO.write(source, text.replace(qualifiedTypeAlias, ""))
      }
      kept: Seq[File]
    }.taskValue
  )

  private def lowerFilter(lowerVerifiedParts: Seq[String]): ScopeFilter =
    ScopeFilter(
      inProjects(lowerVerifiedParts.map(id => LocalProject(id): ProjectReference)*),
      inConfigurations(Compile)
    )

  def verifiedSettings(lowerVerifiedParts: Seq[String]): Seq[Setting[?]] = toolSettings ++ Seq(
    verifiedSources := Def.uncached {
      val own = (Compile / unmanagedSources).value
      val lower = (Compile / unmanagedSources).all(lowerFilter(lowerVerifiedParts)).value.flatten
      own ++ lower
    },
    verify := Def.uncached(proof.tag(LocalLimits.stainlessFork).value),
    Compile / compile := (Compile / compile).dependsOn(verify).value
  )

  private def proof: Def.Initialize[Task[Unit]] = Def.task {
    Def.uncached {
      val log = streams.value.log
      val root = (ThisBuild / baseDirectory).value
      val stray = strayCaches(root)
      if stray.nonEmpty then
        throw new MessageOnlyException(
          stray
            .map(f => s"[M-VERIFY] a Stainless cache outside target/: $f (rewrite/design/verification.md §6)")
            .mkString("\n")
        )
      val own = (Compile / unmanagedSources).value
      val sources = verifiedSources.value
      val work = target.value / "stainless"
      val fresh = sys.props.contains(freshProperty)
      val javaBinary = javaExecutable.value
      val tool = toolClasspath.value
      val part = thisProject.value.id
      val confText = Conf.text(Conf.timeoutSeconds)
      val inputs = proofInputs(part, sources, confText, !fresh)
      if own.nonEmpty && provedInputs.contains(inputs) then
        log.info(s"[M-VERIFY] $part: proved earlier in this sbt session from the same sources and configuration")
      else {
        val result =
          if own.isEmpty then Outcome.Proved(0)
          else stainless(javaBinary, tool, sources, work, confText, Some(Conf.z3MillionsOfResourceUnits), !fresh, log)
        result match {
          case Outcome.Proved(_) =>
            provedInputs.add(inputs)
            log.info(s"[M-VERIFY] $part: ${describe(result)}")
          case _ => throw new MessageOnlyException(describe(result))
        }
      }
    }
  }

  val canarySettings: Seq[Setting[?]] = toolSettings ++ Seq(
    verifyCanaries := Def.uncached(canaryRuns.tag(LocalLimits.stainlessFork).value),
    Test / test := (Test / test).dependsOn(verifyCanaries).evaluated,
    Test / testOnly := (Test / testOnly).dependsOn(verifyCanaries).evaluated
  )

  private def canaryRuns: Def.Initialize[Task[Unit]] = Def.task {
    Def.uncached {
      val log = streams.value.log
      val canaries = baseDirectory.value / "canaries" / canaryDirectory
      val directories = IO.listFiles(canaries).toSeq.filter(_.isDirectory).sortBy(_.getName)
      val javaBinary = javaExecutable.value
      val tool = toolClasspath.value
      val work = target.value / "stainless-canaries"
      val found = directories.map { directory =>
        val sources = (directory ** "*.scala").get().sortBy(_.getPath)
        val (timeoutSeconds, resourceLimit) = canaryLimits(directory.getName)
        val result = stainless(
          javaBinary,
          tool,
          sources,
          work / directory.getName,
          Conf.text(timeoutSeconds),
          resourceLimit,
          cache = false,
          log
        )
        log.info(s"[M-CANARY] ${directory.getName}: ${describe(result).linesIterator.next()}")
        directory.getName -> result
      }.toMap
      val problems = canaryProblems(found)
      if problems.nonEmpty then throw new MessageOnlyException(problems.mkString("\n"))
    }
  }
}
