package histmersion.enforcement

import java.io.InputStream
import java.nio.file.{Files, Path}
import java.util.zip.ZipInputStream

import scala.util.Using

import sbt.*
import sbt.Keys.*
import sbt.util.{
  AbstractActionCacheStore,
  ActionCacheStore,
  ActionResult,
  Digest,
  DiskActionCacheStore,
  GetActionResultRequest,
  UpdateActionResultRequest
}
import xsbti.{FileConverter, HashedVirtualFileRef, VirtualFile}

object SuccessfulResultsCache {
  val successExitCode: Int = 0
  val packedDirectorySuffix: String = ".sbtdir.zip"
  val packedManifest: String = "sbtdir_manifest.json"

  def successful(exitCode: Option[Int]): Boolean = exitCode.forall(_ == successExitCode)

  def packedDirectory(id: String): Boolean = id.endsWith(packedDirectorySuffix)

  def packsNothing(entries: IterableOnce[String]): Boolean =
    entries.iterator.forall(entry => entry == packedManifest || entry.endsWith("/"))

  def zipPacksNothing(zip: InputStream): Boolean =
    Using.resource(new ZipInputStream(zip)) { stream =>
      packsNothing(Iterator.continually(stream.getNextEntry).takeWhile(_ != null).map(_.getName))
    }

  def restoresNothing(packed: Seq[(String, () => Option[InputStream])]): Boolean =
    packed.exists { case (id, open) => packedDirectory(id) && open().exists(zipPacksNothing) }

  def refusal(request: UpdateActionResultRequest): Throwable =
    new IllegalArgumentException(
      s"a result with exit code ${request.exitCode.getOrElse(successExitCode)} is not cached: a failed task runs again"
    )

  def emptyRefusal: Throwable =
    new IllegalArgumentException("a result that packs an empty directory is not cached: the task runs again")

  def storable(request: UpdateActionResultRequest): Either[Throwable, UpdateActionResultRequest] =
    if !successful(request.exitCode) then Left(refusal(request))
    else if restoresNothing(request.outputFiles.map(file => file.id -> (() => Some(file.input())))) then
      Left(emptyRefusal)
    else Right(request)

  def onlySuccessful(stored: Either[Throwable, ActionResult], miss: => Throwable): Either[Throwable, ActionResult] =
    stored.flatMap(result => if successful(result.exitCode) then Right(result) else Left(miss))

  def stores(configured: Seq[ActionCacheStore]): Seq[ActionCacheStore] =
    configured.map {
      case disk: SuccessfulDiskStore  => disk
      case store: SuccessfulStore     => store
      case disk: DiskActionCacheStore => new SuccessfulDiskStore(disk.base, disk.converter)
      case store                      => new SuccessfulStore(store)
    }

  val settings: Seq[Setting[?]] = Seq(Global / cacheStores := stores((Global / cacheStores).value))

  final class SuccessfulDiskStore(base: Path, converter: FileConverter) extends DiskActionCacheStore(base, converter) {
    private def blob(ref: HashedVirtualFileRef): () => Option[InputStream] = () => {
      val file = toCasFile(Digest(ref))
      if Files.isRegularFile(file) then Some(Files.newInputStream(file)) else None
    }

    override def get(request: GetActionResultRequest): Either[Throwable, ActionResult] =
      onlySuccessful(super.get(request), notFound).flatMap(result =>
        if restoresNothing(result.outputFiles.map(ref => ref.id -> blob(ref))) then Left(notFound) else Right(result)
      )

    override def put(request: UpdateActionResultRequest): Either[Throwable, ActionResult] =
      storable(request).flatMap(super.put)

    override def toString: String = s"SuccessfulDiskStore($base)"
  }

  final class SuccessfulStore(val underlying: ActionCacheStore) extends AbstractActionCacheStore with AutoCloseable {
    override def storeName: String = underlying.storeName

    override def get(request: GetActionResultRequest): Either[Throwable, ActionResult] =
      onlySuccessful(underlying.get(request), notFound)

    override def put(request: UpdateActionResultRequest): Either[Throwable, ActionResult] =
      storable(request).flatMap(underlying.put)

    override def putBlobs(blobs: Seq[VirtualFile]): Seq[HashedVirtualFileRef] = underlying.putBlobs(blobs)

    override def syncBlobs(refs: Seq[HashedVirtualFileRef], outputDirectory: Path): Seq[Path] =
      underlying.syncBlobs(refs, outputDirectory)

    override def findBlobs(refs: Seq[HashedVirtualFileRef]): Seq[HashedVirtualFileRef] = underlying.findBlobs(refs)

    override def close(): Unit = underlying match {
      case closeable: AutoCloseable => closeable.close()
      case _                        => ()
    }

    override def toString: String = s"SuccessfulStore($underlying)"
  }
}
