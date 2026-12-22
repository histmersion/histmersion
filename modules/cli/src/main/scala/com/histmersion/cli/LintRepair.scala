package com.histmersion

import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

package cli {
  import api.data.checks.{Lint, LintOperations}
  import api.kernel.operation.{Answer, Command, Operation}
  import api.library.LibraryOperations
  import api.library.formatting.{FormatMarkdown, FormatReport}
  import api.research.articles.ArticleOperations
  import cli.kernel.{Exit, Fields, FileAccess, Shell, Transport}
  import util.console.Console

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import hearth.kindlings.jsoniterjson.Json
  import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
  import sttp.model.Uri

  import scala.annotation.tailrec

  final class LintRepair(transport: Transport, reach: Shell.Reach, files: FileAccess):
    import LintRepair.*

    def run(options: Shell.Options)(using console: Console): Exit =
      if options.help == Shell.Asked.Yes then
        console.line(usage)
        Exit.Done
      else
        val result = for
          subject <- Subject.parsed(options.rest.drop(2).filterNot(_ == jsonFlag).toList, Vector.empty)
          server <- options.server
            .orElse(reach.server)
            .toRight(failure(Exit.Usage, "name the server with --server or cli.server-url"))
            .flatMap(value => Uri.parse(value).left.map(_ => failure(Exit.Usage, "the server URL cannot be read")))
          shown <- repaired(server, subject)
        yield
          console.line(
            if options.json == Shell.Asked.Yes || options.rest.contains(jsonFlag) then
              shown.fold(writeToString(_), writeToString(_))
            else shown.fold(FormatMarkdown.report(_).shown, Lint.Fixed.markdown(_).shown)
          )
          Exit.Done
        result.fold(problem => { console.problem(problem.reason); problem.exit }, identity)

    private def repaired(server: Uri, subject: Subject): Either[Transport.Rejected, Either[FormatReport, Lint.Fixed]] =
      subject match
        case Subject.Article(slug) =>
          asked(
            ArticleOperations.operation(ArticleOperations.FixArticleFormat),
            server.addPath("api", "articles", slug, "lint", "fix"),
            None
          ).map(Left(_))
        case Subject.Source(citekey) =>
          asked(
            LibraryOperations.operation(LibraryOperations.FixSourceFormat),
            server.addPath("api", "sources", citekey, "lint", "fix"),
            None
          ).map(Left(_))
        case Subject.File(path)    => file(server, path).map(Left(_))
        case Subject.Corpus(rules) =>
          corpus(server.addPath("api", "lint", "fix").addParams(rules.map("rule" -> _)*), None).map(Right(_))

    @tailrec private def corpus(url: Uri, done: Option[Lint.Fixed]): Either[Transport.Rejected, Lint.Fixed] =
      asked(LintOperations.operation(LintOperations.Fix), url, None) match
        case Left(problem) => Left(problem)
        case Right(pass)   =>
          val total = done.fold(pass)(_.followedBy(pass))
          Lint.Fixed.again(pass) match
            case Lint.Fixed.Repeat.Again => corpus(url, Some(total))
            case Lint.Fixed.Repeat.Done  => Right(total)

    private def file(server: Uri, path: String): Either[Transport.Rejected, FormatReport] =
      for
        note <- files.read(path).left.map(failure(Exit.NotFound, _))
        parts = Note.split(note.text)
        report <- asked(
          ArticleOperations.operation(ArticleOperations.LintText),
          server.addPath("api", "lint", "text"),
          Some(
            writeToString(
              Fields.objectOf(
                Vector(
                  "text" -> Json.fromString(parts.body),
                  "field" -> Json.fromString("body"),
                  "fix" -> Json.fromBoolean(true)
                )
              )
            )
          )
        )
        _ <- report.text
          .map(_.shown)
          .filter(_ != parts.body)
          .fold[Either[Transport.Rejected, Unit]](Right(()))(fixed =>
            val (directory, relative) = Note.place(path)
            files
              .write(directory = directory, relative = relative, text = parts.head + fixed)
              .left
              .map(failure(Exit.Fault, _))
          )
      yield FormatReport(FormatReport.Subject.lift.carried(Label.of(note.name)), report.issues, report.fixed, None)

    private def asked[I, O](operation: Operation[I, O], url: Uri, body: Option[String]): Either[Transport.Rejected, O] =
      transport
        .send(Transport.Request(method = Command.Method.Post, url = url, body = body, key = reach.key))
        .left
        .map(value => failure(Exit.Unreachable, value.reason))
        .flatMap(response =>
          Answer.of(operation, response.status, response.body) match
            case Answer.Answered(value) => Right(value)
            case Answer.Refused(error)  =>
              Left(failure(Exit.of(error.outcome), error.problems.toVector.map(_.text.shown).mkString("; ")))
            case Answer.Garbled => Left(failure(Exit.Fault, "the server's lint answer cannot be read"))
        )

  object LintRepair:
    def selected(arguments: Vector[String]): Boolean = arguments.take(2) == Vector("lint", "repair")

    private val jsonFlag = "--json"

    def usage: String =
      "lint repair [--rule <name>]... | --article <slug> | --source <citekey> | --file <path> [--json]"

    private def failure(exit: Exit, sentence: String): Transport.Rejected = Transport.Rejected(exit, sentence)

    private type Label = Label.T
    private object Label extends Newtype[String, Pure]:
      def of(name: String): Label = carry(name)

    enum Subject derives CanEqual:
      case Corpus(rules: Vector[String])
      case Article(slug: String)
      case Source(citekey: String)
      case File(path: String)

    object Subject:
      @tailrec def parsed(arguments: List[String], rules: Vector[String]): Either[Transport.Rejected, Subject] =
        arguments match
          case Nil                          => Right(Corpus(rules))
          case "--rule" :: rule :: rest     => parsed(rest, rules :+ rule)
          case "--article" :: slug :: Nil   => single(rules, Article(slug))
          case "--source" :: citekey :: Nil => single(rules, Source(citekey))
          case "--file" :: path :: Nil      => single(rules, File(path))
          case other :: _                   => Left(failure(Exit.Usage, s"lint repair does not take '$other'; $usage"))

      private def single(rules: Vector[String], subject: Subject): Either[Transport.Rejected, Subject] =
        Either.cond(rules.isEmpty, subject, failure(Exit.Usage, s"--rule repairs the corpus, not one record; $usage"))

    final case class Note(head: String, body: String)

    object Note:
      private val fence = "---"

      def split(text: String): Note =
        val lines = text.split("\n", -1).toVector
        if lines.headOption.map(_.stripLineEnd.trim).contains(fence) then
          lines.indexWhere(_.trim == fence, 1) match
            case -1    => Note(head = "", body = text)
            case close =>
              val head = lines.take(close + 1).mkString("\n") + "\n"
              Note(head = head, body = text.drop(head.length))
        else Note(head = "", body = text)

      def place(path: String): (String, String) =
        val cut = path.lastIndexOf('/')
        val directory = if cut < 0 then "." else if cut == 0 then "/" else path.take(cut)
        (directory, path.drop(cut + 1))
}
