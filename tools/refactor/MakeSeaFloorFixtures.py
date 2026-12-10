import argparse
import gzip
import hashlib
import json
from pathlib import Path
import struct
import subprocess
import tempfile
import zlib


REFERENCE = "097d9e7d49180b4add395f3e21a9276f6ea7ffd6"


ADAPTER = '''package com.histmersion.util.basemap

import com.histmersion.{ByteCount, ByteOffset}
import com.histmersion.api.Api
import com.histmersion.api.basemap.Basemap
import com.histmersion.api.jobs.JobInfo
import com.histmersion.config.AppConfig
import com.histmersion.domain.Creator
import com.histmersion.util.database.WritePermit
import com.histmersion.util.jobs.Job
import com.histmersion.util.problem.Problem
import com.histmersion.util.storage.{Reservation, Storage}
import java.nio.file.{Files, Path}
import java.time.{Clock, Instant, ZoneOffset}
import org.ekrich.config.ConfigFactory
import scala.jdk.CollectionConverters.*

object SeaFloorFixture:
  def main(args: Array[String]): Unit =
    val input = Path.of(args(0))
    val root = Path.of(args(1))
    val mode = args(2)
    val environment = Map(
      "HISTMERSION_BASEMAP_DIR" -> root.toString,
      "HISTMERSION_BASEMAP_BBOX" -> (if mode == "gebco" then "0,0,90,90" else "world"),
      "HISTMERSION_BASEMAP_MIN_FREE_GB" -> "0",
      "HISTMERSION_BASEMAP_REQUEST_GAP_MS" -> "0",
      "HISTMERSION_BASEMAP_BATHYMETRY_SOURCE" -> mode,
      "HISTMERSION_BASEMAP_BATHYMETRY_MAX_ZOOM" -> "1",
      "HISTMERSION_BASEMAP_GEBCO_MAX_ZOOM" -> "1",
      "HISTMERSION_BASEMAP_BATHYMETRY_URL" -> "https://pmtiles.test/terrarium/{z}/{x}/{y}.png",
      "HISTMERSION_BASEMAP_GEBCO_URL" -> "https://pmtiles.test/grid/n{north}s{south}w{west}e{east}.tif"
    )
    val config = AppConfig.load(ConfigFactory.parseMap(environment.asJava)).basemap
    val grid = Files.readAllBytes(input.resolve("grid.tif"))
    val remote = RemoteFile(RemoteFile.Size(grid.length.toLong), Some(RemoteFile.Etag("fixture-grid")))
    val http = new RangeHttp:
      def text(url: RangeHttp.Url): Either[Problem, RangeHttp.ResponseText] =
        throw IllegalStateException("unexpected text request")
      def bytes(url: RangeHttp.Url, offset: ByteOffset, length: ByteCount)
          : Either[Problem, (RangeHttp.ResponseBytes, RemoteFile)] =
        Right((RangeHttp.ResponseBytes(grid.slice(offset.value.toInt, (offset.value + length.value).toInt)), remote))
      def download(url: RangeHttp.Url, offset: ByteOffset, length: ByteCount, to: Reservation)
          : Either[Problem, RemoteFile] =
        to.output().write(grid, offset.value.toInt, length.value.toInt)
        Right(remote)
      override def file(url: RangeHttp.Url): Either[Problem, Option[RangeHttp.ResponseBytes]] =
        val name = url.value.stripPrefix("https://pmtiles.test/terrarium/").replace('/', '-')
        val path = input.resolve(name)
        Right(if mode == "gebco" || !Files.isRegularFile(path) then None
          else Some(RangeHttp.ResponseBytes(Files.readAllBytes(path))))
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
        body(_ => ()).fold(problem => throw IllegalStateException(problem.toString), _ => ())
        Right(JobInfo(JobInfo.Id("fixture"), JobInfo.Kind("basemap-fetch"), JobInfo.Status("done")))
    given Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    given Creator.New = Creator.New.Manual(Creator.Surface.Cli)
    val storage = Storage(_ => Some(root), () => root.resolve("scratch"))
    val service = BasemapService(() => config, storage,
      () => if mode == "gebco" then SeaFloorGrid.Gebco else SeaFloorGrid.Etopo1, jobs, () => http)
    service.fetch(Basemap.FetchQuery(layer = Basemap.FetchQuery.Layer("bathymetry")))
      .fold(error => throw IllegalStateException(error.toString), _ => ())
    service.reader(Basemap.Layer.Bathymetry)
      .fold(problem => throw IllegalStateException(problem.toString), _.foreach(_.close()))
'''


def grid():
    fields = [
        (256, 4, 1, 2), (257, 4, 1, 2), (258, 3, 1, 16), (259, 3, 1, 1),
        (273, 4, 2, 208), (277, 3, 1, 1), (278, 4, 1, 1), (284, 3, 1, 1),
        (339, 3, 1, 2), (33550, 12, 3, 224), (33922, 12, 6, 248), (42113, 2, 7, 304),
    ]
    image = bytearray(262152)
    struct.pack_into("<2sHIH", image, 0, b"II", 42, 8, len(fields))
    for index, field in enumerate(fields):
        struct.pack_into("<HHII", image, 10 + 12 * index, *field)
    struct.pack_into("<II", image, 208, 262144, 262148)
    struct.pack_into("<ddd", image, 224, 44.5, 45.0, 0.0)
    struct.pack_into("<dddddd", image, 248, 0.0, 0.0, 0.0, 0.0, 90.0, 0.0)
    image[304:311] = b"-32768\0"
    struct.pack_into("<hhhh", image, 262144, 1, -32768, -7, 9)
    return bytes(image)


def png(height):
    value = int((height + 32768) * 256)
    pixel = bytes((value >> 16, (value >> 8) & 255, value & 255))

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0)) + chunk(
        b"IDAT", zlib.compress(b"\0" + pixel)
    ) + chunk(b"IEND", b"")


def record(reference, output):
    revision = subprocess.check_output(["git", "-C", str(reference), "rev-parse", "HEAD"], text=True).strip()
    if revision != REFERENCE:
        raise ValueError(f"reference checkout must be {REFERENCE}, found {revision}")
    output.mkdir(parents=True, exist_ok=True)
    inputs = {"grid.tif": grid(), "0-0-0.png": png(-100), "1-0-0.png": png(-100),
              "1-0-1.png": png(10), "1-1-1.png": png(-200)}
    for name, content in inputs.items():
        encoded = gzip.compress(content, mtime=0) if name.endswith(".tif") else content
        (output / (name + ".gz" if name.endswith(".tif") else name)).write_bytes(encoded)
    with tempfile.TemporaryDirectory(prefix="histmersion-seafloor-oracle-") as temporary:
        directory = Path(temporary)
        source = directory / "source"
        source.mkdir()
        (source / "SeaFloorFixture.scala").write_text(ADAPTER, encoding="utf-8")
        fixture = directory / "input"
        fixture.mkdir()
        for name, content in inputs.items():
            (fixture / name).write_bytes(content)
        for mode in ("etopo1", "gebco"):
            root = directory / mode
            root.mkdir()
            arguments = " ".join(json.dumps(str(value)) for value in (fixture, root, mode))
            command = (f"set server / Test / unmanagedSourceDirectories += file({json.dumps(str(source))});"
                       f"server/Test/runMain com.histmersion.util.basemap.SeaFloorFixture {arguments}")
            subprocess.run(["sbt", "--client", command], cwd=reference, stdin=subprocess.DEVNULL, check=True)
            content = (root / "bathymetry.pmtiles").read_bytes()
            (output / f"{mode}.pmtiles").write_bytes(content)
            print(f"{mode}: {len(content)} bytes, SHA-256 {hashlib.sha256(content).hexdigest()}", flush=True)
        subprocess.run(["sbt", "--client", "reload"], cwd=reference, stdin=subprocess.DEVNULL, check=True)
    (output / "README.md").write_text(
        "# Pinned sea-floor generation fixtures\n\n"
        f"Both archives were made by the unmodified BasemapService at master `{REFERENCE}`.\n"
        "Only the scheduler and HTTP adapters are replaced: jobs execute inline and all responses are synthetic.\n"
        "No network service or database is used. The injected clock is the Unix epoch; maximum zoom is 1.\n"
        "ETOPO1 covers the world with four PNG responses and one 404. GEBCO covers `0,0,90,90`,\n"
        "uses the compressed two-by-two signed grid, and receives 404 for all outside-region fallback tiles.\n"
        "Regenerate with `tools/refactor/MakeSeaFloorFixtures.py --reference-checkout <pinned-checkout>`\n"
        "under the repository's pinned JDK. Replay compares all bytes without metadata normalization.\n",
        encoding="utf-8",
    )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference-checkout", type=Path, required=True)
    parser.add_argument("--output", type=Path, default=Path(__file__).resolve().parents[2] /
                        "modules/util/basemap/infra/src/test/resources/seafloor")
    arguments = parser.parse_args()
    record(arguments.reference_checkout.resolve(), arguments.output.resolve())


if __name__ == "__main__":
    main()
