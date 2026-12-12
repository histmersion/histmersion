package com.histmersion
package domain.library.collections

import domain.kernel.problem.Problems
import domain.library.ingest.Upload
import domain.library.sources.Source
import util.nonempty.NonEmptyVector
import util.storage.Content

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference

final class Shelf extends Collection.Provider:
  private val state: AtomicReference[Vector[Collection.Item]] = AtomicReference(Vector(Shelf.book, Shelf.lent))
  private val writes: AtomicReference[Vector[Collection.Id]] = AtomicReference(Vector.empty)
  def written: Vector[Collection.Id] = writes.get()
  def list: Either[Problems, Vector[Collection.Info]] = Right(Vector(Shelf.info))
  def info(name: Collection.Name): Either[Problems, Collection.Info] = Right(Shelf.info)
  def search(name: Collection.Name, query: Collection.Query): Either[Problems, Vector[Collection.Item]] =
    Right(Collection.Limit.take(query.limit, state.get()))
  def item(name: Collection.Name, id: Collection.Id): Either[Problems, Collection.Item] =
    state.get().find(_.id == id).toRight(NonEmptyVector.one(Collection.Problem.Missing(name, id)))
  def original(
      name: Collection.Name,
      id: Collection.Id,
      format: Option[Upload.Extension]
  ): Either[Problems, Collection.Copy] =
    item(name, id).map(_ => Shelf.copy)
  def add(
      name: Collection.Name,
      metadata: Collection.Metadata,
      copy: Collection.Copy
  ): Either[Problems, Collection.Id] =
    val id = Collection.Id("77")
    val _ = state.updateAndGet(
      _ :+ Collection.Item(id, metadata, Vector(copy.upload.name.extension), Vector.empty, Collection.Access.Open)
    )
    val _ = writes.updateAndGet(_ :+ id)
    Right(id)
  def replace(name: Collection.Name, id: Collection.Id, copy: Collection.Copy): Either[Problems, Unit] =
    item(name, id).map { _ =>
      val _ = writes.updateAndGet(_ :+ id)
    }
  def update(
      name: Collection.Name,
      id: Collection.Id,
      metadata: Collection.Metadata
  ): Either[Problems, Vector[Collection.Change]] =
    preview(name, id, metadata).map { changes =>
      val _ = state.updateAndGet(_.map(item => if item.id == id then item.modify(_.metadata).setTo(metadata) else item))
      val _ = writes.updateAndGet(_ :+ id)
      changes
    }
  def preview(
      name: Collection.Name,
      id: Collection.Id,
      metadata: Collection.Metadata
  ): Either[Problems, Vector[Collection.Change]] =
    item(name, id).map(current =>
      if current.metadata == metadata then Vector.empty
      else
        Vector(
          Collection.Change(
            name = Collection.Text("title"),
            before = current.metadata.title.getOrElse(Collection.Text("")),
            after = metadata.title.getOrElse(Collection.Text(""))
          )
        )
    )
  def updateAll(
      name: Collection.Name,
      proposed: Vector[Collection.Proposed],
      mode: Collection.Mode
  ): Either[Problems, Vector[Collection.Updated]] = Right(
    proposed.map(entry =>
      Collection.Updated(
        entry.id,
        if mode == Collection.Mode.Apply then update(name, entry.id, entry.metadata)
        else preview(name, entry.id, entry.metadata)
      )
    )
  )

  def set(name: Collection.Name, id: Collection.Id, fields: Vector[Collection.Field]): Either[Problems, Unit] =
    item(name, id).map { _ =>
      val _ = writes.updateAndGet(_ :+ id)
    }

object Shelf:
  def metadata: Collection.Metadata = Collection.Metadata(
    title = Some(Collection.Text("A Zq book")),
    authors = Vector(Collection.Text("Ivy Zqbook")),
    published = Some(Collection.Text("1911-01-01")),
    publisher = Some(Collection.Text("Zq Press")),
    description = Some(Collection.Text("<p>A description.</p>")),
    tags = Vector.empty,
    identifiers = Map.empty
  )
  def book: Collection.Item =
    Collection.Item(Collection.Id("1"), metadata, Vector(Upload.Extension("pdf")), Vector.empty, Collection.Access.Open)
  def lent: Collection.Item =
    book.modify(_.id).setTo(Collection.Id("2")).modify(_.access).setTo(Collection.Access.LendingOnly)
  def info: Collection.Info = Collection.Info(
    Collection.Name.calibre,
    title = Collection.Text("Calibre"),
    description = Collection.Text("A fixture library"),
    Collection.Capability.values.toSet,
    Vector.empty
  )
  def copy: Collection.Copy = Collection.Copy(
    Upload(Upload.Name("paper.pdf"), Upload.Bytes.copied(Content.utf8("%PDF fixture").toBytes)),
    Source.Provenance("calibre"),
    None
  )
