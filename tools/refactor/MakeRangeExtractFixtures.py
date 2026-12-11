import argparse
import gzip
import hashlib
import json
from pathlib import Path
import struct
import subprocess
import tempfile


REFERENCE = "097d9e7d49180b4add395f3e21a9276f6ea7ffd6"
CASES = ("vector-trim", "vector-keep-all", "vector-numeric", "terrain", "focus", "contract")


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
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters.*

object RangeExtractFixture:
  def main(args: Array[String]): Unit =
    val input = Files.readAllBytes(Path.of(args(0)))
    val root = Path.of(args(1))
    val mode = args(2)
    val vector = mode.startsWith("vector-") || mode == "contract"
    val focus = mode == "focus"
    val box = if focus then "0,0,90,90" else if mode == "vector-numeric" then "-180,-90,180,90" else "world"
    val environment = Map(
      "HISTMERSION_BASEMAP_DIR" -> root.toString,
      "HISTMERSION_BASEMAP_BBOX" -> box,
      "HISTMERSION_BASEMAP_MIN_FREE_GB" -> "0",
      "HISTMERSION_BASEMAP_REQUEST_GAP_MS" -> "0",
      "HISTMERSION_BASEMAP_BUILDS_URL" -> "https://pmtiles.test/builds.json",
      "HISTMERSION_BASEMAP_VECTOR_URL" -> "https://pmtiles.test/{build}",
      "HISTMERSION_BASEMAP_BUILD" -> "fixture.pmtiles",
      "HISTMERSION_BASEMAP_MAX_ZOOM" -> "5",
      "HISTMERSION_BASEMAP_DROP" -> "physical",
      "HISTMERSION_BASEMAP_TERRAIN_URL" -> "https://pmtiles.test/terrain.pmtiles",
      "HISTMERSION_BASEMAP_TERRAIN_MAX_ZOOM" -> (if focus then "1" else "5")
    )
    val config = AppConfig.load(ConfigFactory.parseMap(environment.asJava)).basemap
    val requests = ListBuffer.empty[String]
    val remote = RemoteFile(RemoteFile.Size(input.length.toLong),
      Some(RemoteFile.Etag(if mode == "contract" then "\\\"recorded\\\"" else "fixture-archive")))
    val http = new RangeHttp:
      def text(url: RangeHttp.Url): Either[Problem, RangeHttp.ResponseText] =
        requests += s"text\\t${url.value}"
        Right(RangeHttp.ResponseText(s"""[{"key":"fixture.pmtiles","size":${input.length}}]"""))
      def bytes(url: RangeHttp.Url, offset: ByteOffset, length: ByteCount)
          : Either[Problem, (RangeHttp.ResponseBytes, RemoteFile)] =
        requests += s"bytes\\t${url.value}\\t${offset.value}\\t${length.value}"
        Right((RangeHttp.ResponseBytes(input.slice(offset.value.toInt, (offset.value + length.value).toInt)), remote))
      def download(url: RangeHttp.Url, offset: ByteOffset, length: ByteCount, to: Reservation)
          : Either[Problem, RemoteFile] =
        requests += s"download\\t${url.value}\\t${offset.value}\\t${length.value}"
        to.output().write(input, offset.value.toInt, length.value.toInt)
        Right(remote)
      override def file(url: RangeHttp.Url): Either[Problem, Option[RangeHttp.ResponseBytes]] =
        throw IllegalStateException("unexpected whole-file request")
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
    val service = BasemapService(() => config, storage, () => SeaFloorGrid.Etopo1, jobs, () => http)
    if mode == "contract" then
      def obtained[E, A](result: Either[E, A]): A = result.fold(error => throw IllegalStateException(error.toString), identity)
      val source = BasemapFetch.Source(RangeHttp.Url("https://pmtiles.test/vector.pmtiles"),
        BasemapFetch.Source.Label("https://pmtiles.test/vector.pmtiles"))
      val pace = BasemapFetch.Pace(BasemapFetch.Pace.GapMs(0L), ByteCount(1048576L), BasemapFetch.Pace.Overfetch(0.05))
      val plan = obtained(BasemapFetch.plan(http, source, Basemap.World, BasemapFetch.Plan.MaxZoom(1), pace, _ => ()))
      val files = service.files
      obtained(files.makeDirectory())
      val workKey = service.work(Basemap.Layer.Vector)
      val work = files.sub(workKey)
      BasemapFetch.prepare(work, BasemapFetch.stateOf(plan, BasemapFetch.Note("")))
      obtained(BasemapFetch.download(http, plan, work, pace, _ => (), _ => Right(())))
      val metadata = BasemapFetch.localMetadata(plan, Set.empty, BasemapFetch.Attribution("test attribution"),
        BasemapFetch.FetchedAt(Instant.EPOCH.toString), Basemap.Layer.Vector,
        Some((BasemapFetch.Filtered.Whole, BasemapFetch.FilterSpec(""))))
      obtained(BasemapFetch.assemble(plan, work, files, service.key(Basemap.Layer.Vector),
        tile => Right(Some(tile)), BasemapFetch.localHeader(plan), metadata, _ => ()))
      val _ = files.deleteTree(workKey)
    else service.fetch(Basemap.FetchQuery(
      layer = Basemap.FetchQuery.Layer(if vector then "vector" else "terrain"),
      maxZoom = Some(Basemap.FetchQuery.MaxZoom(5)),
      bbox = Some(Basemap.FetchQuery.Bbox(box)),
      keepAll = if mode == "vector-keep-all" then Basemap.FetchQuery.KeepAll.KeepAll else Basemap.FetchQuery.KeepAll.Trim,
      focus = Option.when(focus)(Basemap.FetchQuery.Focus("oracle"))
    )).fold(error => throw IllegalStateException(error.toString), _ => ())
    val reader = if focus then service.readerAt(service.focusKey(Basemap.Focus.Name("oracle")))
      else service.reader(if vector then Basemap.Layer.Vector else Basemap.Layer.Terrain)
    reader.fold(problem => throw IllegalStateException(problem.toString), _.foreach(_.close()))
    Files.writeString(root.resolve("requests.tsv"), requests.mkString("", "\\n", "\\n"))
'''


def varint(value):
    output = bytearray()
    while value >= 128:
        output.append((value & 127) | 128)
        value >>= 7
    output.append(value)
    return bytes(output)


def first_tile(seed):
    offset, length = struct.unpack_from("<QQ", seed, 8)
    directory = gzip.decompress(seed[offset:offset + length])
    if directory[0] != 1:
        raise ValueError("the seed must contain exactly one entry")
    value = 0
    shift = 0
    for byte in directory[1:]:
        value |= (byte & 127) << shift
        if byte < 128:
            return value
        shift += 7
    raise ValueError("the seed's tile ID is truncated")


def archive(seed, tile, vector):
    gap = bytes((165,)) * 257
    values = (3, first_tile(seed), 1, 1, 1, 1, 1, len(tile), len(tile), len(tile), 1, len(tile) + len(gap) + 1, 1)
    directory = gzip.compress(b"".join(varint(value) for value in values), mtime=0)
    document = {"name": "synthetic range input", "attribution": "upstream fixture credit"}
    if vector:
        document["vector_layers"] = [{"id": "physical"}, {"id": "rivers"}]
    metadata = gzip.compress(json.dumps(document, separators=(",", ":")).encode(), mtime=0)
    data = tile + gap + tile
    output = bytearray(16384)
    output[:127] = seed[:127]
    struct.pack_into("<11Q", output, 8, 127, len(directory), 127 + len(directory), len(metadata),
                     0, 0, len(output), len(data), 3, 3, 2)
    output[96:102] = bytes((0, 2, 2 if vector else 1, 1 if vector else 2, 3, 3))
    struct.pack_into("<4iB2i", output, 102, -1800000000, -850511288, 1800000000, 850511288, 3, 0, 0)
    output[127:127 + len(directory)] = directory
    start = 127 + len(directory)
    output[start:start + len(metadata)] = metadata
    return bytes(output) + data


def contract_archive(seed):
    directory = gzip.compress(b"".join(varint(value) for value in (2, 0, 4, 1, 1, 4, 3, 1, 0)), mtime=0)
    output = bytearray(seed[:127])
    struct.pack_into("<11Q", output, 8, 127, len(directory), 0, 0, 0, 0, 127 + len(directory), 7, 2, 2, 2)
    output[96:102] = bytes((0, 2, 2, 1, 0, 1))
    struct.pack_into("<4iB2i", output, 102, -1800000000, -850000000, 1800000000, 850000000, 0, 0, 0)
    return bytes(output) + directory + bytes((1, 2, 3, 4, 5, 6, 7))


def record(reference, output):
    revision = subprocess.check_output(["git", "-C", str(reference), "rev-parse", "HEAD"], text=True).strip()
    if revision != REFERENCE:
        raise ValueError(f"reference checkout must be {REFERENCE}, found {revision}")
    dirty = subprocess.check_output(["git", "-C", str(reference), "status", "--porcelain", "--untracked-files=no"], text=True)
    if dirty:
        raise ValueError("the reference checkout has tracked changes")
    resources = Path(__file__).resolve().parents[2] / "modules/util/basemap/infra/src/test/resources"
    seed = (resources / "master-label-tile.pmtiles").read_bytes()
    offset, length = struct.unpack_from("<QQ", seed, 56)
    inputs = {"vector": archive(seed, seed[offset:offset + length], True),
              "terrain": archive(seed, (resources / "seafloor/1-0-0.png").read_bytes(), False),
              "contract": contract_archive(seed)}
    output.mkdir(parents=True, exist_ok=True)
    for name, content in inputs.items():
        (output / f"{name}-input.pmtiles").write_bytes(content)
    with tempfile.TemporaryDirectory(prefix="histmersion-range-oracle-") as temporary:
        directory = Path(temporary)
        source = directory / "source"
        source.mkdir()
        (source / "RangeExtractFixture.scala").write_text(ADAPTER, encoding="utf-8")
        commands = [f"set server / Test / unmanagedSourceDirectories += file({json.dumps(str(source))})"]
        for mode in CASES:
            root = directory / mode
            root.mkdir()
            kind = "contract" if mode == "contract" else "vector" if mode.startswith("vector-") else "terrain"
            arguments = " ".join(json.dumps(str(value)) for value in (output / f"{kind}-input.pmtiles", root, mode))
            commands.append(f"server/Test/runMain com.histmersion.util.basemap.RangeExtractFixture {arguments}")
        try:
            subprocess.run(["sbt", "-J-Xmx8g", "--client", ";".join(commands)], cwd=reference,
                           stdin=subprocess.DEVNULL, check=True)
        finally:
            subprocess.run(["sbt", "-J-Xmx8g", "--client", "reload"], cwd=reference,
                           stdin=subprocess.DEVNULL, check=True)
        manifest = []
        for mode in CASES:
            root = directory / mode
            name = "terrain-focus/oracle.pmtiles" if mode == "focus" else (
                "vector.pmtiles" if mode.startswith("vector-") or mode == "contract" else "terrain.pmtiles")
            content = (root / name).read_bytes()
            (output / f"{mode}.pmtiles").write_bytes(content)
            (output / f"{mode}.requests.tsv").write_bytes((root / "requests.tsv").read_bytes())
            for path in sorted(root.rglob("*")):
                if path.name == "requests.tsv":
                    continue
                relative = path.relative_to(root).as_posix()
                if path.is_file():
                    stored = path.read_bytes()
                    manifest.append(f"{mode}\tfile\t{relative}\t{len(stored)}\t{hashlib.sha256(stored).hexdigest()}")
                else:
                    manifest.append(f"{mode}\tdirectory\t{relative}")
            print(f"{mode}: {len(content)} bytes, SHA-256 {hashlib.sha256(content).hexdigest()}", flush=True)
        (output / "cache-tree.tsv").write_text("\n".join(manifest) + "\n", encoding="utf-8")
    (output / "README.md").write_text(
        "# Pinned range-extract fixtures\n\n"
        f"The unmodified BasemapService at master `{REFERENCE}` produced the five extraction cases.\n"
        "The scheduler runs inline, HTTP serves the two synthetic inputs, and the clock is the Unix epoch.\n"
        "No network service or database is used. Each input has three adjacent tile IDs: two equal tile\n"
        "contents separated by a 257-byte gap, and a third entry aliasing the first content. The vector\n"
        "payload is the pinned Natural Earth label tile; the terrain payload is the sea-floor PNG fixture.\n"
        "Inputs cover zoom 3; requests ask for zoom 5 to record clipping. Vector cases drop physical,\n"
        "keep every layer, and distinguish world from numeric world bounds. Focus starts above zoom 1.\n"
        "The contract case uses the same revision's range planner, metadata builder and archive writer\n"
        "with an identity tile transform. Its two opaque payloads reproduce the service contract's\n"
        "synthetic input; they are not valid vector tiles. This case records the output layout without\n"
        "asking a vector decoder to interpret those opaque bytes.\n"
        "The request records include the original range coalescing; cache-tree.tsv records every surviving\n"
        "relative directory and file with its size and SHA-256. Output bytes are never normalized.\n"
        "Regenerate with `python3 tools/refactor/MakeRangeExtractFixtures.py --reference-checkout <pinned-checkout>`\n"
        "under the repository's pinned JDK.\n", encoding="utf-8")


def copy_contract(output):
    server = Path(__file__).resolve().parents[2] / "modules/server/src/test/resources/oracle/basemap"
    if (server / "vector.pmtiles").read_bytes() != (output / "contract-input.pmtiles").read_bytes():
        raise ValueError("the server's upstream input differs from the original contract input")
    content = (output / "contract.pmtiles").read_bytes()
    rows = (output / "cache-tree.tsv").read_text(encoding="utf-8").splitlines()
    recorded = next(row.split("\t") for row in rows if row.startswith("contract\tfile\tvector.pmtiles\t"))
    if int(recorded[3]) != len(content) or recorded[4] != hashlib.sha256(content).hexdigest():
        raise ValueError("the original contract output differs from its recorded tree")
    (server / "original-vector-extract.pmtiles").write_bytes(content)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference-checkout", type=Path, required=True)
    parser.add_argument("--copy-contract-only", action="store_true")
    parser.add_argument("--output", type=Path, default=Path(__file__).resolve().parents[2] /
                        "modules/util/basemap/infra/src/test/resources/range-extract")
    arguments = parser.parse_args()
    if not arguments.copy_contract_only:
        record(arguments.reference_checkout.resolve(), arguments.output.resolve())
    copy_contract(arguments.output.resolve())


if __name__ == "__main__":
    main()
