package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.database.{ReadTx, Transactor}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.sources.{Source, SourceService}
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec

trait CitationService:
  def neighbors(citekey: Citekey, kinds: Set[Edge.Kind]): Either[Problems, Vector[Neighbor]]
  def graph(citekey: Citekey, depth: Option[Cited.Graph.Depth]): Either[Problems, Cited.Graph]
  def contradictions(asked: Contradiction.Asked): Either[Problems, Vector[Contradiction]]
  def articles(names: Set[Edge.Name]): Either[Problems, Map[Edge.Name, Articles.Title]]
  def disagreeing(citekeys: Set[Citekey]): Either[Problems, Vector[Cited.Graph.Link]]

object CitationService:
  final case class Site(
      sources: SourceService,
      articles: Articles,
      depth: Cited.Graph.Depth,
      deepest: Cited.Graph.Depth
  )

  def apply(transactor: Transactor, repository: Edge.Repository, site: Site): CitationService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def current(site: Site, citekey: Citekey): Either[Problems, Citekey] =
    site.sources.current(citekey).map(_.getOrElse(citekey))

  private def named(site: Site, neighbors: Vector[Neighbor]): Either[Problems, Vector[Neighbor]] =
    val unresolved = neighbors.collect { case Neighbor(_, _, Neighbor.Other.Unresolved(name), _, _) => name }.toSet
    if unresolved.isEmpty then Right(neighbors)
    else site.articles.titles(unresolved).map(titles => neighbors.map(_.named(titles)))

  private def drawn(
      root: Citekey,
      depth: Cited.Graph.Depth,
      nodes: Vector[Cited.Graph.Node],
      links: Set[Cited.Graph.Link]
  ) =
    val ids = nodes.map(_.cited.citekey).toSet
    Cited.Graph(
      root = root,
      depth = depth,
      nodes = nodes,
      links = links.toVector.filter(link => ids.contains(link.from) && ids.contains(link.to)).sorted
    )

  private def disputed(status: Source.Status): Option[Source.Status] = status match
    case Source.Status.Contested | Source.Status.Superseded | Source.Status.Debunked | Source.Status.Retracted =>
      Some(status)
    case Source.Status.Foundational | Source.Status.Current | Source.Status.Unassessed => None

  final private class Implementation(transactor: Transactor, repository: Edge.Repository, site: Site)
      extends CitationService:
    def neighbors(citekey: Citekey, kinds: Set[Edge.Kind]): Either[Problems, Vector[Neighbor]] =
      current(site, citekey)
        .flatMap(found => transactor.read(repository.neighbors(found, kinds)))
        .flatMap(listed => named(site, listed))

    def articles(names: Set[Edge.Name]): Either[Problems, Map[Edge.Name, Articles.Title]] =
      site.articles.titles(names)

    def disagreeing(citekeys: Set[Citekey]): Either[Problems, Vector[Cited.Graph.Link]] =
      if citekeys.isEmpty then Right(Vector.empty) else transactor.read(repository.disagreeing(citekeys))

    def graph(citekey: Citekey, depth: Option[Cited.Graph.Depth]): Either[Problems, Cited.Graph] =
      val reach = depth.getOrElse(site.depth).within(site.deepest)
      current(site, citekey).flatMap(root =>
        transactor
          .read(walk(step = Cited.Graph.Depth.of(0), reach = reach, Set(root), Vector.empty, Set.empty))
          .map((nodes: Vector[Cited.Graph.Node], links: Set[Cited.Graph.Link]) => drawn(root, reach, nodes, links))
      )

    def contradictions(asked: Contradiction.Asked): Either[Problems, Vector[Contradiction]] =
      asked.about match
        case Some(citekey) =>
          current(site, citekey).flatMap(found => transactor.read(repository.disagreements(Some(found), since = None)))
        case None =>
          transactor.read(
            repository.disagreements(None, asked.since).flatMap(edged => repository.disputed.map(edged ++ _))
          )

    @tailrec
    private def walk(
        step: Cited.Graph.Depth,
        reach: Cited.Graph.Depth,
        frontier: Set[Citekey],
        nodes: Vector[Cited.Graph.Node],
        links: Set[Cited.Graph.Link]
    )(using ReadTx): Either[Problems, (Vector[Cited.Graph.Node], Set[Cited.Graph.Link])] =
      if frontier.isEmpty then Right((nodes, links))
      else
        repository.cited(frontier) match
          case Left(problems) => Left(problems)
          case Right(found)   =>
            val grown = nodes ++ found.sortBy(_.citekey).map(cited => Cited.Graph.Node(cited = cited, depth = step))
            if step.steps >= reach.steps then Right((grown, links))
            else
              repository.touching(frontier) match
                case Left(problems)  => Left(problems)
                case Right(touching) =>
                  val seen = grown.map(_.cited.citekey).toSet
                  val next = touching.flatMap(link => Vector(link.from, link.to)).filterNot(seen.contains).toSet
                  walk(step = Cited.Graph.Depth.of(step.steps + 1), reach = reach, next, grown, links ++ touching)

  final class InMemory(state: AtomicReference[LibraryState], site: Site) extends CitationService:
    def articles(names: Set[Edge.Name]): Either[Problems, Map[Edge.Name, Articles.Title]] =
      site.articles.titles(names)

    def disagreeing(citekeys: Set[Citekey]): Either[Problems, Vector[Cited.Graph.Link]] =
      Right(
        state
          .get()
          .edges
          .filter(edge =>
            edge.kind.stance == Edge.Stance.Disagrees && (citekeys.contains(edge.from) || citekeys.contains(edge.to))
          )
          .map(edge => Cited.Graph.Link(from = edge.from, to = edge.to, kind = edge.kind))
          .distinct
          .sorted
      )

    def neighbors(citekey: Citekey, kinds: Set[Edge.Kind]): Either[Problems, Vector[Neighbor]] =
      current(site, citekey).flatMap { found =>
        val library = state.get()
        def wanted(kind: Edge.Kind): Option[Edge.Kind] = Option.when(kinds.isEmpty || kinds.contains(kind))(kind)
        val out = library.edges
          .filter(_.from == found)
          .flatMap(edge =>
            wanted(edge.kind)
              .flatMap(_ => library.sources.get(edge.to))
              .map(source => Neighbor(Neighbor.Direction.Out, edge.kind, listed(source), edge.creator, edge.created))
          )
        val parked = library.unresolved
          .filter(_.from == found)
          .flatMap(edge =>
            wanted(edge.kind).map(_ =>
              Neighbor(Neighbor.Direction.Out, edge.kind, Neighbor.Other.Unresolved(edge.to), edge.creator, None)
            )
          )
        val in = library.edges
          .filter(_.to == found)
          .flatMap(edge =>
            wanted(edge.kind)
              .flatMap(_ => library.sources.get(edge.from))
              .map(source => Neighbor(Neighbor.Direction.In, edge.kind, listed(source), edge.creator, edge.created))
          )
        named(site, (out ++ parked ++ in).sortBy(neighbor => (neighbor.direction, neighbor.kind, neighbor.other.name)))
      }

    def graph(citekey: Citekey, depth: Option[Cited.Graph.Depth]): Either[Problems, Cited.Graph] =
      val reach = depth.getOrElse(site.depth).within(site.deepest)
      current(site, citekey).map { root =>
        val library = state.get()
        @tailrec
        def walk(
            step: Int,
            frontier: Set[Citekey],
            nodes: Vector[Cited.Graph.Node],
            links: Set[Cited.Graph.Link]
        ): (Vector[Cited.Graph.Node], Set[Cited.Graph.Link]) =
          if frontier.isEmpty then (nodes, links)
          else
            val found = frontier.toVector.sorted
              .flatMap(library.sources.get)
              .map(source => Cited.Graph.Node(cited = Cited.of(source), depth = Cited.Graph.Depth.of(step)))
            val grown = nodes ++ found
            if step >= reach.steps then (grown, links)
            else
              val touching = library.edges
                .filter(edge => frontier.contains(edge.from) || frontier.contains(edge.to))
                .map(edge => Cited.Graph.Link(from = edge.from, to = edge.to, kind = edge.kind))
              val seen = grown.map(_.cited.citekey).toSet
              val next = touching.flatMap(link => Vector(link.from, link.to)).filterNot(seen.contains).toSet
              walk(step + 1, next, grown, links ++ touching)
        val (nodes, links) = walk(0, Set(root), Vector.empty, Set.empty)
        drawn(root, reach, nodes, links)
      }

    def contradictions(asked: Contradiction.Asked): Either[Problems, Vector[Contradiction]] =
      val library = state.get()
      val disagreeing = library.edges.filter(_.kind.stance == Edge.Stance.Disagrees)
      def side(
          about: Citekey,
          direction: Neighbor.Direction,
          kind: Edge.Kind,
          other: Citekey
      ): Option[Contradiction] =
        for
          source <- library.sources.get(about)
          opposite <- library.sources.get(other)
        yield Contradiction(Cited.of(source), Some(Contradiction.Side(direction, kind, Cited.of(opposite))))
      val sides = disagreeing.flatMap(edge =>
        Vector(
          side(about = edge.from, Neighbor.Direction.Out, edge.kind, other = edge.to),
          side(about = edge.to, Neighbor.Direction.In, edge.kind, other = edge.from)
        ).flatten
      )
      def order(contradiction: Contradiction) =
        (
          contradiction.cited.citekey,
          contradiction.side.map(_.direction),
          contradiction.side.map(_.kind),
          contradiction.side.map(_.other.citekey)
        )
      asked.about match
        case Some(citekey) =>
          current(site, citekey).map(found => sides.filter(_.cited.citekey == found).sortBy(order))
        case None =>
          val edged = sides.filter(contradiction => asked.since.forall(since => recent(contradiction, since)))
          val touched = disagreeing.flatMap(edge => Vector(edge.from, edge.to)).toSet
          val alone = library.sources.values.toVector
            .filterNot(source => touched.contains(source.citekey))
            .flatMap(source => disputed(source.status).map(_ => Contradiction(Cited.of(source), None)))
            .sortBy(_.cited.citekey)
          Right(edged.sortBy(order) ++ alone)

    private def listed(source: Source): Neighbor.Other =
      Neighbor.Other.Listed(citekey = source.citekey, title = source.title, status = source.status)

    private def recent(contradiction: Contradiction, since: Year): Boolean =
      contradiction.side.flatMap(_.other.year).forall(year => Ordering[Year].gteq(year, since))
