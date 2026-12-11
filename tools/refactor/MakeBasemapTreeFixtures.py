import argparse
import difflib
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tempfile


REFERENCE = "097d9e7d49180b4add395f3e21a9276f6ea7ffd6"


ADAPTER = r'''package com.histmersion.util.basemap

import com.histmersion.{ByteCount, ByteOffset}
import com.histmersion.api.Api
import com.histmersion.api.basemap.Basemap
import com.histmersion.api.jobs.JobInfo
import com.histmersion.config.{AppConfig, BasemapLabelsConfig, BasemapOnDemandConfig, BasemapTerrainConfig}
import com.histmersion.domain.Creator
import com.histmersion.util.database.WritePermit
import com.histmersion.util.jobs.Job
import com.histmersion.util.problem.Problem
import com.histmersion.util.storage.{Reservation, Storage}
import hearth.kindlings.optics.syntax.*
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, StandardOpenOption}
import java.time.{Clock, Instant, ZoneOffset}
import org.ekrich.config.ConfigFactory
import scala.jdk.CollectionConverters.*

object BasemapTreeFixture:
  def main(args: Array[String]): Unit =
    val input = Path.of(args(0))
    val root = Path.of(args(1))
    val prefix = if args(2) == "fake" then "fake://" else "https://pmtiles.test/"
    Files.createDirectories(input)
    val builds = List("20261018.pmtiles" -> 1, "20261019.pmtiles" -> -1)
      .map((name, size) => s"""{"key":"$name","size":$size}""")
      .mkString("[", ",", "]")
    val vector = BasemapFixtures.LocalRange(
      BasemapFixtures.vectorArchive(input.resolve("vector.pmtiles"), PmTiles.Zoom(5)),
      builds = RangeHttp.ResponseText(builds)
    )
    val terrain = BasemapFixtures.LocalRange(
      BasemapFixtures.terrainArchive(input.resolve("terrain.pmtiles"), PmTiles.Zoom(5))
    )
    Files.writeString(input.resolve("ranges.geojson"), BasemapServiceSuite.Ranges.value, UTF_8)
    Files.writeString(input.resolve("rivers.geojson"), BasemapServiceSuite.Rivers.value, UTF_8)
    val environment = Map(
      "HISTMERSION_BASEMAP_DIR" -> root.resolve("basemap").toString,
      "HISTMERSION_BASEMAP_BBOX" -> "22,35,29,41",
      "HISTMERSION_BASEMAP_MIN_FREE_GB" -> "0",
      "HISTMERSION_BASEMAP_REQUEST_GAP_MS" -> "0",
      "HISTMERSION_BASEMAP_BUILDS_URL" -> (prefix + "builds.json"),
      "HISTMERSION_BASEMAP_VECTOR_URL" -> (prefix + "v/{build}"),
      "HISTMERSION_BASEMAP_BUILD" -> "latest",
      "HISTMERSION_BASEMAP_MAX_ZOOM" -> "4",
      "HISTMERSION_BASEMAP_VECTOR_ON_DEMAND" -> "true",
      "HISTMERSION_BASEMAP_VECTOR_ON_DEMAND_MAX_ZOOM" -> "5",
      "HISTMERSION_BASEMAP_TERRAIN_URL" -> (prefix + "t"),
      "HISTMERSION_BASEMAP_TERRAIN_MAX_ZOOM" -> "3",
      "HISTMERSION_BASEMAP_TERRAIN_ON_DEMAND" -> "true",
      "HISTMERSION_BASEMAP_TERRAIN_ON_DEMAND_MAX_ZOOM" -> "5",
      "HISTMERSION_BASEMAP_LABELS_URL" -> (prefix + "ne/{file}.geojson"),
      "HISTMERSION_BASEMAP_BATHYMETRY_URL" -> (prefix + "sea/{z}/{x}/{y}.png"),
      "HISTMERSION_BASEMAP_BATHYMETRY_MAX_ZOOM" -> "3",
      "HISTMERSION_BASEMAP_BATHYMETRY_ON_DEMAND" -> "true"
    )
    val config = AppConfig.load(ConfigFactory.parseMap(environment.asJava)).basemap
      .modify(_.labels.files).setTo(List(BasemapLabelsConfig.Files("ranges"), BasemapLabelsConfig.Files("rivers")))
      .modify(_.labels.maxZoom).setTo(BasemapLabelsConfig.MaxZoom(6))
      .modify(_.terrain.focusRegions).setTo(List(BasemapTerrainConfig.FocusRegions("crete 23,34.8,26.5,35.7")))
      .modify(_.vector.onDemand.requestsPerSecond).setTo(BasemapOnDemandConfig.RequestsPerSecond(1000.0))
      .modify(_.terrain.onDemand.requestsPerSecond).setTo(BasemapOnDemandConfig.RequestsPerSecond(1000.0))
      .modify(_.bathymetry.onDemand.requestsPerSecond).setTo(BasemapOnDemandConfig.RequestsPerSecond(1000.0))
      .modify(_.bathymetry.onDemand.maxZoom).setTo(BasemapOnDemandConfig.MaxZoom(3))
    val http = new RangeHttp:
      private def source(url: RangeHttp.Url): RangeHttp = if url.value.startsWith(prefix + "v") then vector else terrain
      def text(url: RangeHttp.Url): Either[Problem, RangeHttp.ResponseText] =
        if url.value == prefix + "ne/ranges.geojson" then Right(BasemapServiceSuite.Ranges)
        else if url.value == prefix + "ne/rivers.geojson" then Right(BasemapServiceSuite.Rivers)
        else vector.text(url)
      def bytes(url: RangeHttp.Url, offset: ByteOffset, length: ByteCount)
          : Either[Problem, (RangeHttp.ResponseBytes, RemoteFile)] = source(url).bytes(url, offset, length)
      def download(url: RangeHttp.Url, offset: ByteOffset, length: ByteCount, to: Reservation)
          : Either[Problem, RemoteFile] = source(url).download(url, offset, length, to)
      override def file(url: RangeHttp.Url): Either[Problem, Option[RangeHttp.ResponseBytes]] =
        url.value.stripPrefix(prefix + "sea/").stripSuffix(".png").split('/').toList match
          case z :: x :: y :: Nil =>
            Right(Option.when(x != "0")(RangeHttp.ResponseBytes(s"PNG$z/$x/$y".getBytes(UTF_8))))
          case _ => throw IllegalStateException("unexpected whole-file request")
    val jobs = new BasemapJobs:
      private val gate = WritePermit.Gate()
      def running: Option[BasemapJobs.Description] = None
      def guarded[A](op: BasemapJobs.Operation)(body: WritePermit ?=> Either[Api.Error, A]): Either[Api.Error, A] =
        gate.writing(body)
      def busy(what: BasemapJobs.Target, code: Option[Api.Error.Code]): Api.Error =
        throw IllegalStateException("unexpected concurrent fixture job")
      def start(kind: Job.Kind, about: BasemapJobs.Description, what: BasemapJobs.Target,
          code: Option[Api.Error.Code])(
          body: (BasemapJobs.Target => Unit) => Either[Problem, BasemapJobs.Description]
      )(using WritePermit)(using Creator.New): Either[Api.Error, JobInfo] =
        Files.writeString(input.resolve("job-descriptions.tsv"), s"${args(2)}\t${kind.value}\t${about.value}\n",
          UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        body(_ => ()).fold(problem => throw IllegalStateException(problem.toString), _ => ())
        Right(JobInfo(JobInfo.Id("fixture"), JobInfo.Kind("basemap-fetch"), JobInfo.Status("done")))
    given Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    given Creator.New = Creator.New.Manual(Creator.Surface.Cli)
    val storage = Storage(_ => Some(root.resolve("basemap")), () => root.resolve("scratch"))
    val service = BasemapService(() => config, storage, () => SeaFloorGrid.Etopo1, jobs, () => http)
    def fetched(query: Basemap.FetchQuery): Unit =
      service.fetch(query).fold(error => throw IllegalStateException(error.toString), _ => ())
    fetched(Basemap.FetchQuery())
    fetched(Basemap.FetchQuery(focus = Some(Basemap.Focus.Name("crete"))))
    fetched(Basemap.FetchQuery(layer = Basemap.FetchQuery.Layer("terrain"),
      maxZoom = Some(Basemap.FetchQuery.MaxZoom(4)), bbox = Some(Basemap.FetchQuery.Bbox("22.5,37.4,23.2,37.9"))))
    List(("vector", 4, 9L, 6L), ("vector", 4, 0L, 0L), ("terrain", 5, 0L, 0L),
      ("terrain", 5, 1L, 1L), ("bathymetry", 3, 4L, 3L)).foreach { (layer, zoom, column, row) =>
      service.tile(Basemap.Layer.Wire(layer), Basemap.Zoom(zoom), Basemap.Tile.Column(column), Basemap.Tile.Row(row))
        .fold(problem => throw IllegalStateException(problem.toString), _ => ())
    }
    if !service.status.available.available then throw IllegalStateException("the fixture archives are unavailable")
    service.remove(Basemap.RemoveQuery(Basemap.RemoveQuery.Layer("none"), focus = Some(Basemap.Focus.Name("crete"))))
      .fold(error => throw IllegalStateException(error.toString), _ => ())
    List(Basemap.Layer.Vector, Basemap.Layer.Terrain, Basemap.Layer.Labels, Basemap.Layer.Bathymetry).foreach { layer =>
      service.reader(layer).fold(problem => throw IllegalStateException(problem.toString), _.foreach(_.close()))
    }
    service.readerAt(service.focusKey(Basemap.Focus.Name("bbox-22p5-37p4-23p2-37p9")))
      .fold(problem => throw IllegalStateException(problem.toString), _.foreach(_.close()))
'''


def tree(root):
    entries = []
    for path in sorted(root.rglob("*"), key=lambda path: path.relative_to(root).as_posix()):
        relative = path.relative_to(root).as_posix()
        if path.is_dir():
            entries.append(f"d {relative}/")
        elif path.suffix == ".pmtiles":
            entries.append(f"f {relative}")
        else:
            entries.append(f"f {relative} {path.stat().st_size}")
    return "\n".join(entries) + "\n"


def manifest(root):
    entries = []
    for path in sorted(root.rglob("*"), key=lambda path: path.relative_to(root).as_posix()):
        relative = path.relative_to(root).as_posix()
        if path.is_dir():
            entries.append(f"directory\t{relative}")
        else:
            content = path.read_bytes()
            entries.append(f"file\t{relative}\t{len(content)}\t{hashlib.sha256(content).hexdigest()}")
    return "\n".join(entries) + "\n"


def record(reference, output):
    revision = subprocess.check_output(["git", "-C", str(reference), "rev-parse", "HEAD"], text=True).strip()
    if revision != REFERENCE:
        raise ValueError(f"reference checkout must be {REFERENCE}, found {revision}")
    dirty = subprocess.check_output(["git", "-C", str(reference), "status", "--porcelain", "--untracked-files=no"], text=True)
    if dirty:
        raise ValueError("the reference checkout has tracked changes")
    original = (reference / "modules/server/src/test/resources/oracle/data-tree.txt").read_text(encoding="utf-8")
    expected = "\n".join(line for line in original.splitlines() if line.startswith(("d basemap/", "f basemap/"))) + "\n"
    with tempfile.TemporaryDirectory(prefix="histmersion-basemap-tree-") as temporary:
        directory = Path(temporary)
        source = directory / "source"
        source.mkdir()
        (source / "BasemapTreeFixture.scala").write_text(ADAPTER, encoding="utf-8")
        inputs = directory / "inputs"
        commands = [f"set server / Test / unmanagedSourceDirectories += file({json.dumps(str(source))})"]
        for mode in ("fake", "https"):
            root = directory / mode
            root.mkdir()
            arguments = " ".join(json.dumps(str(value)) for value in (inputs, root, mode))
            commands.append(f"server/Test/runMain com.histmersion.util.basemap.BasemapTreeFixture {arguments}")
        try:
            subprocess.run(["sbt", "-J-Xmx8g", "--client", ";".join(commands)], cwd=reference,
                           stdin=subprocess.DEVNULL, check=True)
        finally:
            subprocess.run(["sbt", "-J-Xmx8g", "--client", "reload"], cwd=reference,
                           stdin=subprocess.DEVNULL, check=True)
        actual = tree(directory / "fake")
        if actual != expected:
            difference = "".join(difflib.unified_diff(expected.splitlines(True), actual.splitlines(True),
                                                    fromfile="original data-tree.txt", tofile="inline replay"))
            raise ValueError("the original workload does not reproduce its recorded tree:\n" + difference)
        output.mkdir(parents=True, exist_ok=True)
        (output / "master-tree.txt").write_text(expected, encoding="utf-8")
        shutil.copytree(inputs, output / "inputs", dirs_exist_ok=True)
        for mode in ("fake", "https"):
            root = directory / mode
            shutil.copytree(root, output / mode, dirs_exist_ok=True)
            (output / f"{mode}-tree.txt").write_text(tree(root), encoding="utf-8")
            (output / f"{mode}-manifest.tsv").write_text(manifest(root), encoding="utf-8")
        print("The original fake-URL workload matches every recorded basemap tree line.", flush=True)
    (output / "README.md").write_text(
        "# Pinned combined basemap workload\n\n"
        f"The unmodified service at master `{REFERENCE}` produced both trees.\n"
        "The workload is DataTreeOracleSuite.basemapRun: fetch four layers, create named Crete and\n"
        "bbox focus archives, demand five coordinates, and remove only Crete. Original test helpers\n"
        "produce the vector/terrain archives and two GeoJSON inputs. Jobs execute inline and the clock\n"
        "is the Unix epoch; neither a network service nor a database is used.\n\n"
        "The fake-URL replay first has to match every basemap line from the committed original\n"
        "data-tree.txt. The second replay uses granted HTTPS URLs because the new outbound policy\n"
        "requires HTTPS. Its different source strings are actual inputs to the original service;\n"
        "no archive, metadata, tile or recorded answer is normalized. Both complete trees and every\n"
        "file's size and SHA-256 are retained. The tree text follows the original snapshot format,\n"
        "which omits PMTiles lengths; manifests and binary files preserve those too.\n\n"
        "The inputs also retain the original queued job descriptions for both URL replays.\n\n"
        "Regenerate with `python3 tools/refactor/MakeBasemapTreeFixtures.py --reference-checkout <pinned-checkout>`\n"
        "under the repository's pinned JDK.\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference-checkout", type=Path, required=True)
    parser.add_argument("--output", type=Path, default=Path(__file__).resolve().parents[2] /
                        "modules/util/basemap/infra/src/test/resources/combined-tree")
    arguments = parser.parse_args()
    record(arguments.reference_checkout.resolve(), arguments.output.resolve())


if __name__ == "__main__":
    main()
