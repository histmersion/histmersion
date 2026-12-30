package histmersion.enforcement

import java.nio.file.Path

import sbt.*
import sbt.Keys.*
import sbt.util.{
  AbstractActionCacheStore,
  ActionCacheStore,
  ActionResult,
  DiskActionCacheStore,
  GetActionResultRequest,
  UpdateActionResultRequest
}
import xsbti.{FileConverter, HashedVirtualFileRef, VirtualFile}

object SuccessfulResultsCache {
  val successExitCode: Int = 0

  def successful(exitCode: Option[Int]): Boolean = exitCode.forall(_ == successExitCode)

  def refusal(request: UpdateActionResultRequest): Throwable =
    new IllegalArgumentException(
      s"a result with exit code ${request.exitCode.getOrElse(successExitCode)} is not cached: a failed task runs again"
    )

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
    override def get(request: GetActionResultRequest): Either[Throwable, ActionResult] =
      onlySuccessful(super.get(request), notFound)

    override def put(request: UpdateActionResultRequest): Either[Throwable, ActionResult] =
      if successful(request.exitCode) then super.put(request) else Left(refusal(request))

    override def toString: String = s"SuccessfulDiskStore($base)"
  }

  final class SuccessfulStore(val underlying: ActionCacheStore) extends AbstractActionCacheStore with AutoCloseable {
    override def storeName: String = underlying.storeName

    override def get(request: GetActionResultRequest): Either[Throwable, ActionResult] =
      onlySuccessful(underlying.get(request), notFound)

    override def put(request: UpdateActionResultRequest): Either[Throwable, ActionResult] =
      if successful(request.exitCode) then underlying.put(request) else Left(refusal(request))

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
