package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.{Content, Files, Key, Location, Root, StorageProblem}
import scala.caps.SharedCapability

final class StorageBasemapStore(files: Files^) extends BasemapStore, SharedCapability:
  def where: BasemapStore.Where = BasemapStore.Where.lifted(files.location.productPrefix)

  def keyOf(layer: Basemap.Layer): Key =
    Key.lift.parsed(layer.file).getOrElse(Key.Root)

  def list: Either[Problems, Vector[Key]] = files.list(Key.Root)

  def read(layer: Basemap.Layer): Either[Problems, Option[Vector[Byte]]] =
    files.read(keyOf(layer)) match
      case Right(content) => Right(Some(content.toBytes.toVector))
      case Left(problems) =>
        problems.head match
          case StorageProblem.Missing(_, _) => Right(None)
          case _                            => Left(problems)

  def write(layer: Basemap.Layer, bytes: Vector[Byte]): Either[Problems, Unit] =
    files.write(keyOf(layer), Content.ofVector(bytes))

  def delete(layer: Basemap.Layer): Either[Problems, BasemapStore.Bytes] =
    val key = keyOf(layer)
    files.read(key) match
      case Right(content) => files.delete(key).map(_ => BasemapStore.Bytes.lifted(content.size))
      case Left(problems) =>
        problems.head match
          case StorageProblem.Missing(_, _) => Right(BasemapStore.Bytes.lifted(0L))
          case _                            => Left(problems)

  def open(layer: Basemap.Layer): Either[Problems, Option[PmTiles.File]] =
    read(layer).flatMap {
      case None        => Right(None)
      case Some(bytes) =>
        PmTiles.File.open(bytes).map(Some(_)).left.map(problem => NonEmptyVector.one(problem))
    }

object StorageBasemapStore:
  def mount(location: Location, root: Root): Either[Problems, BasemapStore] =
    Files.mount(location, root) match
      case Right(files)   => Right(StorageBasemapStore(files))
      case Left(problems) => Left(problems)

  def inMemory: BasemapStore = StorageBasemapStore(Files.inMemory(Location.Basemap))
