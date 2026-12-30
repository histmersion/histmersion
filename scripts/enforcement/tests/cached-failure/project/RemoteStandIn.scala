import java.nio.file.Path

import sbt.util.{
  ActionCacheStore,
  ActionResult,
  DiskActionCacheStore,
  GetActionResultRequest,
  UpdateActionResultRequest
}
import xsbti.{FileConverter, HashedVirtualFileRef, VirtualFile}

final class RemoteStandIn(base: Path, converter: FileConverter) extends ActionCacheStore {
  private val shared = DiskActionCacheStore(base, converter)

  override def storeName: String = "remote-stand-in"

  override def put(request: UpdateActionResultRequest): Either[Throwable, ActionResult] = shared.put(request)

  override def get(request: GetActionResultRequest): Either[Throwable, ActionResult] =
    shared.get(request).map(_.withOrigin(storeName))

  override def putBlobs(blobs: Seq[VirtualFile]): Seq[HashedVirtualFileRef] = shared.putBlobs(blobs)

  override def syncBlobs(refs: Seq[HashedVirtualFileRef], outputDirectory: Path): Seq[Path] =
    shared.syncBlobs(refs, outputDirectory)

  override def findBlobs(refs: Seq[HashedVirtualFileRef]): Seq[HashedVirtualFileRef] = shared.findBlobs(refs)
}
