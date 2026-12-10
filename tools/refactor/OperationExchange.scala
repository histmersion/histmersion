//> using scala 3.7.4
//> using dep ch.epfl.scala:scalafix-core_2.13:0.14.9

import scala.meta.*
import scalafix.v1.*

class OperationExchange extends SyntacticRule("OperationExchange") {
  private val owner = "com.histmersion.api.kernel.operation"
  private case class Calls(method: String, inputs: List[Term], outputs: List[Term])

  override def fix(implicit doc: SyntacticDocument): Patch = {
    val imported = doc.tree.collect {
      case importer: Importer if importer.ref.syntax == owner => importer
    }
    val local = doc.tree.collect { case Pkg(ref, _) if ref.syntax == owner => ref }.nonEmpty
    val admitted = local || imported.exists(_.importees.exists {
      case Importee.Name(Name("Operation")) => true
      case _: Importee.Wildcard             => true
      case _                                => false
    })
    if !admitted then Patch.empty
    else {
      val assignments = doc.tree.collect {
        case application: Term.Apply if application.fun.syntax == "Operation" =>
          application.argClause.values.collect { case assignment @ Term.Assign(Term.Name("endpoint"), endpoint) =>
            assignment -> endpoint
          }
      }.flatten
      val rewritten = assignments.map { case (assignment, endpoint) =>
        exchange(endpoint) match {
          case Right(text)  => Patch.replaceTree(assignment, "exchange = " + text).atomic
          case Left(reason) => Patch.lint(Diagnostic("shape", reason, endpoint.pos))
        }
      }
      val changed = assignments.filter { case (_, endpoint) => exchange(endpoint).isRight }
      val importPatch = if changed.isEmpty || local then Patch.empty
      else {
        val needed = List("Exchange", "Input", "Output")
        imported.headOption.fold(Patch.empty) { importer =>
          val wildcard = importer.importees.exists { case _: Importee.Wildcard => true; case _ => false }
          val names = imported.flatMap(_.importees.collect { case Importee.Name(name) => name.value }).toSet
          val missing = if wildcard then Nil else needed.filterNot(names)
          if missing.isEmpty then Patch.empty
          else
            Patch.replaceTree(
              importer,
              Importer(importer.ref, importer.importees ++ missing.map(name => Importee.Name(Name(name)))).syntax
            )
        }
      }
      val obsolete = doc.tree.collect {
        case importer: Importer if importer.ref.syntax == "sttp.tapir" =>
          importer.importees.collect {
            case selector @ Importee.Name(name)
                if Set("stringToPath", "byteArrayBody", "statusCode").contains(name.value) =>
              val remaining = doc.tree.collect {
                case reference: Term.Name
                    if reference.value == name.value &&
                      !changed.exists { case (assignment, _) => encloses(assignment, reference) } =>
                  reference
                case infix: Term.ApplyInfix
                    if name.value == "stringToPath" && infix.op.value == "/" &&
                      !changed.exists { case (assignment, _) => encloses(assignment, infix) } =>
                  infix
              }
              if changed.nonEmpty && remaining.isEmpty then Patch.removeImportee(selector) else Patch.empty
          }
      }.flatten
      rewritten.asPatch + importPatch + obsolete.asPatch
    }
  }

  private def encloses(outer: Tree, inner: Tree): Boolean =
    outer.pos.start <= inner.pos.start && outer.pos.end >= inner.pos.end

  private def exchange(term: Term): Either[String, String] =
    calls(term).flatMap { call =>
      for {
        input <- inputOf(call.inputs)
        outputs <- sequence(call.outputs.map(outputOf))
        output <- combined("Output", outputs)
      } yield s"Exchange.${call.method}($input, $output)"
    }

  private def calls(term: Term): Either[String, Calls] = term match {
    case application: Term.Apply =>
      application.fun match {
        case Term.Select(receiver, Term.Name("in")) if application.argClause.values.size == 1 =>
          calls(receiver).map(value => Calls(value.method, value.inputs ++ application.argClause.values, value.outputs))
        case Term.Select(receiver, Term.Name("out")) if application.argClause.values.size == 1 =>
          calls(receiver).map(value => Calls(value.method, value.inputs, value.outputs ++ application.argClause.values))
        case _ => Left("the endpoint has a mapping or builder this migration does not model")
      }
    case Term.Select(Term.Select(Term.Name("Operation"), Term.Name("answering")), method)
        if Set("get", "post", "put", "patch", "delete").contains(method.value) =>
      Right(Calls(method.value, Nil, Nil))
    case _ => Left("the endpoint does not start with Operation.answering and a supported HTTP method")
  }

  private def inputOf(inputs: List[Term]): Either[String, String] = {
    val routes = inputs.filter(isRoute)
    if routes.size > 1 || routes.headOption.exists(route => !inputs.headOption.contains(route)) then
      Left("review a path split across inputs or declared after another input")
    else {
      val route = routes.headOption.map(parts).getOrElse(Right(Nil))
      route.flatMap { segments =>
        val captureParts = segments.filterNot { case _: Lit.String => true; case _ => false }
        val fixed = segments.collect { case text: Lit.String => text.syntax }
        val captureInputs = if captureParts.isEmpty then Right(Nil)
        else {
          var prefix = List.empty[String]
          var result = List.empty[String]
          var failure = Option.empty[String]
          segments.foreach {
            case text: Lit.String                   => prefix = prefix :+ text.syntax
            case capture if root(capture) == "path" =>
              val at = if prefix.isEmpty then "" else prefix.mkString(".at(", ", ", ")")
              result = result :+ (s"Input.capture(${capture.syntax})" + at)
              prefix = Nil
            case _ => failure = Some("review a route segment that is neither a literal nor path[A](name)")
          }
          if failure.nonEmpty then Left(failure.get)
          else {
            val suffix = if prefix.isEmpty then "" else prefix.mkString(".followedBy(", ", ", ")")
            Right(result.dropRight(1) ++ result.lastOption.map(_ + suffix))
          }
        }
        for {
          captures <- captureInputs
          others <- sequence(inputs.filterNot(isRoute).map { term =>
            if root(term) == "query" || root(term).endsWith("Query") then Right(s"Input.query(${term.syntax})")
            else if root(term) == "Operation.json" || term.syntax == "stringBody" || bodyMember(term) then
              Right(s"Input.body(${term.syntax})")
            else Left("review this input: it is not a query, string body, JSON body or named body adapter")
          })
          input <- combined("Input", captures ++ others)
        } yield {
          val prefix = if captureParts.nonEmpty || fixed.isEmpty then "" else fixed.mkString(".at(", ", ", ")")
          input + prefix
        }
      }
    }
  }

  private def bodyMember(term: Term): Boolean = term match {
    case Term.Select(_, Term.Name("body")) => true
    case _                                 => false
  }

  private def isRoute(term: Term): Boolean = term match {
    case _: Lit.String                                   => true
    case infix: Term.ApplyInfix if infix.op.value == "/" => true
    case other                                           => root(other) == "path"
  }

  private def parts(term: Term): Either[String, List[Term]] = term match {
    case infix: Term.ApplyInfix if infix.op.value == "/" && infix.argClause.values.size == 1 =>
      for { left <- parts(infix.lhs); right <- parts(infix.argClause.values.head) } yield left ++ right
    case value: Lit.String              => Right(List(value))
    case value if root(value) == "path" => Right(List(value))
    case _                              => Left("the route has an unsupported segment")
  }

  private def root(term: Term): String = term match {
    case application: Term.Apply     => root(application.fun)
    case application: Term.ApplyType => root(application.fun)
    case Term.Select(receiver, name) if Set("description", "default", "example", "validate").contains(name.value) =>
      root(receiver)
    case other => other.syntax
  }

  private def outputOf(term: Term): Either[String, String] =
    if term.syntax == "byteArrayBody" then Right("Output.bytes")
    else if term.syntax == "statusCode" then Right("Output.status")
    else if root(term) == "header" then Right(s"Output.header(${term.syntax})")
    else if root(term) == "Operation.json" || Set("stringBody", "text").contains(term.syntax) || bodyMember(term) then
      Right(s"Output.body(${term.syntax})")
    else Left("review this output: it is not a supported body, header or status")

  private def combined(owner: String, items: List[String]): Either[String, String] = items match {
    case Nil        => Right(owner + ".empty")
    case one :: Nil => Right(one)
    case many       =>
      Map(2 -> "pair", 3 -> "triple", 4 -> "quadruple", 5 -> "quintuple", 6 -> "sextuple")
        .get(many.size)
        .filter(name => owner == "Input" || name != "sextuple")
        .map(name => many.mkString(owner + "." + name + "(", ", ", ")"))
        .toRight("the tuple has more components than the typed exchange supports")
  }

  private def sequence[A](values: List[Either[String, A]]): Either[String, List[A]] =
    values.foldRight[Either[String, List[A]]](Right(Nil))((value, rest) => for { a <- value; as <- rest } yield a :: as)
}
