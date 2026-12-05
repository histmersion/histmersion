package com.histmersion.api.personal

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.operation.{Catalogue, Operation, Rationale, Surface, Surfaces}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import com.histmersion.util.nonempty.NonEmptyVector
import sttp.tapir.{path, query, stringToPath, Codec, CodecFormat}

sealed trait PersonalOperations[I, O]

object PersonalOperations extends Catalogue[PersonalOperations]:
  case object Bookmarks
      extends PersonalOperations[(Option[Target.Kind], Option[Bookmark.Words], Option[Bookmark.Limit]), Vector[
        Bookmark
      ]]
  case object AddBookmark extends PersonalOperations[Bookmark.New, Bookmark]
  case object EditBookmark extends PersonalOperations[(Bookmark.Id, Bookmark.Edit), Bookmark]
  case object RemoveBookmark extends PersonalOperations[Bookmark.Id, Bookmark]

  def operations: Vector[Catalogue.Declared[PersonalOperations, ?, ?]] =
    val bookmarks: Catalogue.Declared[PersonalOperations, ?, ?] = declare(Bookmarks)
    val addBookmark: Catalogue.Declared[PersonalOperations, ?, ?] = declare(AddBookmark)
    val editBookmark: Catalogue.Declared[PersonalOperations, ?, ?] = declare(EditBookmark)
    val removeBookmark: Catalogue.Declared[PersonalOperations, ?, ?] = declare(RemoveBookmark)
    Vector(bookmarks, addBookmark, editBookmark, removeBookmark)

  private given kinds: Codec[String, Target.Kind, CodecFormat.TextPlain] =
    Operation.word(Target.Kind.values.toSeq)

  private def listed: JsonValueCodec[Vector[Bookmark]] = summon[KindlingsJsonValueCodec[Vector[Bookmark]]]

  private def listedShape: KindlingsSchema[Vector[Bookmark]] = summon[KindlingsSchema[Vector[Bookmark]]]

  private def bySomeone: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("a person keeps their own bookmarks; an agent reads them and never changes them")
    )

  def operation[I, O](declared: PersonalOperations[I, O]): Operation[I, O] = declared match
    case Bookmarks =>
      Operation(
        id = Operation.Id("bookmarks"),
        summary = Operation.Summary("the person's bookmarks, newest first"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "bookmarks")
          .in(
            query[Option[Target.Kind]]("kind")
              .description("only these: source, article, event, place, picture, goal, view, point, period")
          )
          .in(query[Option[Bookmark.Words]]("q").description("words its name, its label or its text holds"))
          .in(query[Option[Bookmark.Limit]]("limit").description("how many (default 200, at most 1000)"))
          .out(Operation.json[Vector[Bookmark]](using listed, listedShape))
      )
    case AddBookmark =>
      Operation(
        id = Operation.Id("bookmark_add"),
        summary = Operation.Summary("bookmark an item, a place on the map, a map view or a period"),
        surfaces = bySomeone,
        endpoint = Operation.answering.post
          .in("api" / "bookmarks")
          .in(Operation.json[Bookmark.New])
          .out(Operation.json[Bookmark])
      )
    case EditBookmark =>
      Operation(
        id = Operation.Id("bookmark_edit"),
        summary = Operation.Summary("change a bookmark's label"),
        surfaces = bySomeone,
        endpoint = Operation.answering.patch
          .in("api" / "bookmarks" / path[Bookmark.Id]("id"))
          .in(Operation.json[Bookmark.Edit])
          .out(Operation.json[Bookmark])
      )
    case RemoveBookmark =>
      Operation(
        id = Operation.Id("bookmark_remove"),
        summary = Operation.Summary("remove a bookmark; it is answered as it was"),
        surfaces = bySomeone,
        endpoint = Operation.answering.delete
          .in("api" / "bookmarks" / path[Bookmark.Id]("id"))
          .out(Operation.json[Bookmark])
      )
