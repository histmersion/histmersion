package com.histmersion
package domain.library

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.time.Year as WireYear
import api.library.Citekey as WireCitekey
import api.library.LibraryMarkdown
import api.library.citations.{
  Contradictions as WireContradictions,
  Edge as WireEdge,
  Graph as WireGraph,
  Neighbor as WireNeighbor
}
import api.library.findings.Finding as WireFinding
import api.library.sources.{Alias as WireAlias, Passages as WirePassages, Source as WireSource, View as WireView}
import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import domain.library.citations.{CitationService, Cited, Contradiction, Edge, Neighbor}
import domain.library.findings.{Finding, FindingService}
import domain.library.notes.SourceNote
import domain.library.sources.{ArticleMentions, Body, Passages, Source, SourceService, View}
import kernel.{Newtype, Refusal}
import util.nonempty.NonEmptyVector

final class LibraryControllers(
    sources: SourceService,
    findings: FindingService,
    citations: CitationService,
    notes: SourceNote.Format,
    images: LibraryControllers.Images
):
  import LibraryControllers.*

  def exported(citekey: WireCitekey): Either[Problems, Markdown] =
    for
      asked <- parsed(citekey)
      found <- sources.get(asked)
      listed <- findings.ofSource(found.citekey)
      linked <- citations.neighbors(found.citekey, Set(Edge.Kind.SupersededBy))
    yield Markdown.lift.carried(notes.written(SourceNote.of(found, listed, linked)))

  def source(citekey: WireCitekey, body: WireSource.WithBody): Either[Problems, WireSource.Shown] =
    for
      asked <- parsed(citekey)
      found <- sources.get(asked)
      listed <- findings.ofSource(found.citekey)
      scan <- if body == WireSource.WithBody(literal = true) then sources.scan(found.citekey) else Right(None)
    yield WireSource.Shown(
      source = wire(found, scan),
      findings = listed.map(wire),
      formatting = Vector.empty,
      illustration = None
    )

  def view(
      citekey: WireCitekey,
      scope: WireView.FullText,
      section: Option[WireView.Section],
      heading: Option[WireView.Heading],
      offset: Option[WireView.Offset],
      chars: Option[WireView.Length]
  ): Either[Problems, Markdown] =
    val read = Body.Asked(
      heading = heading.map(Body.Heading.lift.carried(_)),
      from = offset.map(Body.Offset.lift.carried(_)),
      size = chars.map(Body.Length.lift.carried(_))
    )
    val asked = View.Asked(
      section = section.map(wire),
      scope = if scope == WireView.FullText(literal = true) then View.Scope.FullText else View.Scope.Record,
      read = read
    )
    for
      citekey <- parsed(citekey)
      found <- sources.get(citekey)
      page <- page(found, View.planned(asked), read)
    yield
      val markdown = LibraryMarkdown.view(page)
      page match
        case WireView.Whole(_, _, _) | WireView.Excerpt(_) =>
          images.absolute(WireCitekey.lift.carried(found.citekey), markdown)
        case WireView.Summary(_) | WireView.Findings(_) | WireView.Notes(_) | WireView.Contents(_) => markdown

  private def page(found: Source, part: View.Part, read: Body.Asked): Either[Problems, WireView] = part match
    case View.Part.Whole(tail) =>
      for
        listed <- findings.ofSource(found.citekey)
        end <- ending(found, tail, read)
        mentions <- sources.mentions(found.citekey)
      yield WireView.Whole(
        shown = WireSource.Shown(
          source = wire(found, None),
          findings = listed.map(wire),
          formatting = Vector.empty,
          illustration = None
        ),
        tail = end,
        mentions = mentions.map(wire)
      )
    case View.Part.Summary  => Right(WireView.Summary(wire(found, None)))
    case View.Part.Findings => findings.ofSource(found.citekey).map(listed => WireView.Findings(listed.map(wire)))
    case View.Part.Notes    => Right(WireView.Notes(found.notes.map(WireSource.Notes.lift.carried(_))))
    case View.Part.Toc      => sources.body(found.citekey).map(body => WireView.Contents(body.toc.map(wire)))
    case View.Part.Text     => sources.read(found.citekey, read).map(slice => WireView.Excerpt(wire(slice)))

  private def ending(found: Source, tail: View.Tail, read: Body.Asked): Either[Problems, WireView.Tail] = tail match
    case View.Tail.Bare => Right(WireView.Tail.Bare)
    case View.Tail.Scan =>
      sources
        .scan(found.citekey)
        .map(scan => WireView.Tail.Scan(scan.map(text => WireView.Text.lift.carried(text.cleaned(found.title)))))
    case View.Tail.Sliced => sources.read(found.citekey, read).map(slice => WireView.Tail.Sliced(wire(slice)))

  def passages(
      citekey: WireCitekey,
      query: WirePassages.Query,
      regex: WirePassages.Regex,
      limit: Option[WirePassages.Count],
      context: Option[WirePassages.Units]
  ): Either[Problems, WirePassages] =
    val asked = Passages.Asked(
      query = Passages.Query.lift.carried(query),
      form = if regex == WirePassages.Regex(literal = true) then Passages.Form.Pattern else Passages.Form.Literal,
      shown = limit.map(Passages.Count.lift.carried(_)),
      context = context.map(Body.Length.lift.carried(_))
    )
    parsed(citekey).flatMap(found => sources.passages(found, asked)).map(wire)

  def citekeys: Either[Problems, Vector[WireCitekey]] =
    sources.citekeys.map(_.map(WireCitekey.lift.carried(_)))

  def aliases: Either[Problems, Vector[WireAlias]] =
    sources.aliases.map(
      _.map(alias =>
        WireAlias(alias = WireCitekey.lift.carried(alias.former), citekey = WireCitekey.lift.carried(alias.current))
      )
    )

  def neighbors(citekey: WireCitekey, kinds: List[WireEdge.Kind]): Either[Problems, Vector[WireNeighbor]] =
    parsed(citekey)
      .flatMap(found => citations.neighbors(found, kinds.map(kind).toSet))
      .map(_.map(wire))

  def graph(citekey: WireCitekey, depth: Option[WireGraph.Depth]): Either[Problems, WireGraph] =
    parsed(citekey)
      .flatMap(found => citations.graph(found, depth.map(Cited.Graph.Depth.lift.carried(_))))
      .map(wire)

  def contradictions(citekey: Option[WireCitekey], since: Option[WireYear]): Either[Problems, WireContradictions] =
    for
      about <- citekey.fold[Either[Problems, Option[Citekey]]](Right(None))(asked => parsed(asked).map(Some(_)))
      from <- since.fold[Either[Problems, Option[Year]]](Right(None))(asked =>
        Year.lift.parsed(asked).map(Some(_)).left.map(refused)
      )
      found <- citations.contradictions(Contradiction.Asked(about = about, since = from))
    yield WireContradictions.of(found.map(wire))

object LibraryControllers:
  trait Images:
    def absolute(citekey: WireCitekey, markdown: Markdown): Markdown

  enum Problem extends KernelProblem derives CanEqual:
    case Malformed(newtype: Newtype.Name)
    case HalfPeriod
    case NotClearable(field: Problem.Required)

    def outcome: Outcome = this match
      case Malformed(_)    => Outcome.Usage
      case HalfPeriod      => Outcome.Usage
      case NotClearable(_) => Outcome.Usage

  object Problem:
    enum Required derives CanEqual:
      case Title, Authors, Status

  private def refused[T](refusal: Refusal[T]): Problems = NonEmptyVector.one(Problem.Malformed(refusal.newtype))

  private[library] def parsed(citekey: WireCitekey): Either[Problems, Citekey] =
    Citekey.lift.parsed(citekey).left.map(refused)

  private def wire(section: WireView.Section): View.Section = section match
    case WireView.Section.Summary  => View.Section.Summary
    case WireView.Section.Findings => View.Section.Findings
    case WireView.Section.Notes    => View.Section.Notes
    case WireView.Section.Toc      => View.Section.Toc
    case WireView.Section.Body     => View.Section.Body
    case WireView.Section.All      => View.Section.All

  def wire(slice: Body.Slice): WireView.Slice =
    WireView.Slice(
      text = WireView.Text.lift.carried(slice.text),
      next = WireView.Offset.lift.carried(slice.next),
      more = slice.more.map(WireView.Length.lift.carried(_))
    )

  def wire(entry: Body.Entry): WireView.Entry =
    WireView.Entry(
      heading = WireView.Heading.lift.carried(entry.heading),
      ord = WireView.Count.lift.carried(entry.first),
      chars = WireView.Count.lift.carried(entry.chars)
    )

  def wire(mention: ArticleMentions.Mention): WireView.Mention =
    WireView.Mention(
      slug = WireView.Slug.lift.carried(mention.slug),
      title = mention.title.map(WireView.Title.lift.carried(_))
    )

  def wire(found: Passages): WirePassages =
    WirePassages(
      citekey = WireCitekey.lift.carried(found.citekey),
      query = WirePassages.Query.lift.carried(found.query),
      regex = found.form match
        case Passages.Form.Pattern => WirePassages.Regex(literal = true)
        case Passages.Form.Literal => WirePassages.Regex(literal = false)
      ,
      matches = WirePassages.Count.lift.carried(found.matches),
      capped = found.counting match
        case Passages.Counting.Stopped  => WirePassages.Capped(literal = true)
        case Passages.Counting.Complete => WirePassages.Capped(literal = false)
      ,
      total = WirePassages.Count.lift.carried(found.total),
      passages = found.shown.map(passage =>
        WirePassages.Hit(
          offset = WirePassages.Units.lift.carried(passage.from),
          heading = passage.heading.map(WirePassages.Heading.lift.carried(_)),
          text = WirePassages.Text.lift.carried(passage.text),
          matches = passage.spans.map(span =>
            WirePassages.Span(
              start = WirePassages.Units.lift.carried(span.start),
              end = WirePassages.Units.lift.carried(span.end)
            )
          )
        )
      ),
      bodyChars = WirePassages.Units.lift.carried(found.searched)
    )

  def wire(source: Source, scan: Option[Body.Text]): WireSource.Detail =
    WireSource.Detail(
      citekey = WireCitekey.lift.carried(source.citekey),
      uid = WireSource.Uid.lift.carried(source.uid),
      title = WireSource.Title.lift.carried(source.title),
      authors = source.authors.map(WireSource.Author.lift.carried(_)),
      doi = source.doi.map(WireSource.Doi.lift.carried(_)),
      year = source.year.map(WireYear.lift.carried(_)),
      venue = source.venue.map(WireSource.Venue.lift.carried(_)),
      status = wire(source.status),
      topics = source.topics.map(WireSource.Topic.lift.carried(_)),
      regions = source.regions.map(WireSource.Region.lift.carried(_)),
      tags = source.tags.map(WireSource.Tag.lift.carried(_)),
      periodStart = source.period.map(period => WireYear.lift.carried(period.start)),
      periodEnd = source.period.map(period => WireYear.lift.carried(period.end)),
      summary = source.summary.map(WireSource.Summary.lift.carried(_)),
      notes = source.notes.map(WireSource.Notes.lift.carried(_)),
      provenance = source.provenance.map(WireSource.Provenance.lift.carried(_)),
      ocrMarkdown = scan.map(WireSource.Scan.lift.carried(_)),
      creator = wire(source.creator),
      createdAt = WireSource.Added.lift.carried(source.added),
      updatedAt = WireSource.At.lift.carried(source.updated),
      origin = WireSource.Origin.lift.carried(source.origin)
    )

  def wire(finding: Finding): WireFinding =
    WireFinding(
      uid = WireFinding.Uid.lift.carried(finding.uid),
      claim = WireFinding.Claim.lift.carried(finding.claim),
      regionName = finding.region.map(WireFinding.Region.lift.carried(_)),
      lat = finding.point.map(point => WireFinding.Degrees.lift.carried(point.latitude)),
      lon = finding.point.map(point => WireFinding.Degrees.lift.carried(point.longitude)),
      periodStart = finding.period.map(period => WireYear.lift.carried(period.start)),
      periodEnd = finding.period.map(period => WireYear.lift.carried(period.end)),
      periodName = finding.periodName.map(WireFinding.PeriodName.lift.carried(_)),
      tags = finding.tags.map(WireFinding.Tag.lift.carried(_)),
      confidence = finding.confidence.map(wire),
      significance = finding.significance.map(wire),
      creator = wire(finding.creator),
      createdAt = finding.created.map(created => WireFinding.At.lift.carried(created.toTheSecond))
    )

  private def wire(confidence: Finding.Confidence): WireFinding.Confidence = confidence match
    case Finding.Confidence.High      => WireFinding.Confidence.High
    case Finding.Confidence.Medium    => WireFinding.Confidence.Medium
    case Finding.Confidence.Low       => WireFinding.Confidence.Low
    case Finding.Confidence.Contested => WireFinding.Confidence.Contested

  private def wire(significance: Finding.Significance): WireFinding.Significance = significance match
    case Finding.Significance.Mention      => WireFinding.Significance.Mention
    case Finding.Significance.Discussion   => WireFinding.Significance.Discussion
    case Finding.Significance.Analysis     => WireFinding.Significance.Analysis
    case Finding.Significance.PrimaryTopic => WireFinding.Significance.PrimaryTopic

  def wire(neighbor: Neighbor): WireNeighbor =
    val (title, status, target) = neighbor.other match
      case Neighbor.Other.Listed(_, listedTitle, listedStatus) =>
        (Some(WireNeighbor.Title.lift.carried(listedTitle)), Some(wire(listedStatus)), WireNeighbor.Target.Source)
      case Neighbor.Other.Written(_, writtenTitle) =>
        (Some(WireNeighbor.Title.lift.carried(writtenTitle)), None, WireNeighbor.Target.Article)
      case Neighbor.Other.Unresolved(_) => (None, None, WireNeighbor.Target.Unresolved)
    WireNeighbor(
      direction = wire(neighbor.direction),
      kind = wire(neighbor.kind),
      citekey = WireEdge.Name.lift.carried(neighbor.other.name),
      title = title,
      status = status,
      target = target,
      creator = Some(wire(neighbor.creator)),
      createdAt = neighbor.created.map(created => WireNeighbor.At.lift.carried(created.toTheSecond))
    )

  def wire(graph: Cited.Graph): WireGraph =
    WireGraph(
      root = WireCitekey.lift.carried(graph.root),
      depth = WireGraph.Depth.lift.carried(graph.depth),
      nodes = graph.nodes.map(node =>
        WireGraph.Node(
          id = WireCitekey.lift.carried(node.cited.citekey),
          title = Some(WireSource.Title.lift.carried(node.cited.title)),
          year = node.cited.year.map(WireYear.lift.carried(_)),
          status = Some(wire(node.cited.status)),
          depth = WireGraph.Depth.lift.carried(node.depth)
        )
      ),
      links = graph.links.map(link =>
        WireGraph.Link(
          source = WireCitekey.lift.carried(link.from),
          target = WireCitekey.lift.carried(link.to),
          kind = wire(link.kind)
        )
      )
    )

  def wire(contradiction: Contradiction): WireContradictions.Row =
    val cited = contradiction.cited
    val other = contradiction.side.map(_.other)
    WireContradictions.Row(
      citekey = WireCitekey.lift.carried(cited.citekey),
      title = WireSource.Title.lift.carried(cited.title),
      year = cited.year.map(WireYear.lift.carried(_)),
      status = wire(cited.status),
      direction = contradiction.side.map(side => wire(side.direction)),
      kind = contradiction.side.map(side => wire(side.kind)),
      otherCitekey = other.map(found => WireCitekey.lift.carried(found.citekey)),
      otherTitle = other.map(found => WireSource.Title.lift.carried(found.title)),
      otherYear = other.flatMap(_.year).map(WireYear.lift.carried(_)),
      otherStatus = other.map(found => wire(found.status))
    )

  def wire(creator: Creator): Creation = creator match
    case Creator.Manual(surface) =>
      Creation(Creation.Kind.Manual, known(surface).map(wire), None, None, None, None)
    case Creator.Automated(plugin, workflow, agent, surface) =>
      Creation(
        kind = Creation.Kind.Automated,
        surface = known(surface).map(wire),
        plugin = known(plugin).map(Creation.Plugin.lift.carried(_)),
        workflow = known(workflow).map(Creation.Workflow.lift.carried(_)),
        agent = known(agent).map(wire),
        job = None
      )
    case Creator.Unattributed(surface) =>
      Creation(Creation.Kind.Unattributed, Some(wire(surface)), None, None, None, None)
    case Creator.Unknown(job) =>
      Creation(Creation.Kind.Unknown, None, None, None, None, job.map(Creation.Job.lift.carried(_)))

  private def known[A](part: Creator.Part[A]): Option[A] = part match
    case Creator.Part.Known(name) => Some(name)
    case Creator.Part.Unrecorded  => None

  private def wire(agent: Creator.Agent): Creation.Agent = agent match
    case Creator.Agent.Model(definition, provider, model) =>
      Creation.Agent(
        kind = Creation.Agent.Runner.Model,
        definition = Some(Creation.Definition.lift.carried(definition)),
        provider = Some(Creation.Provider.lift.carried(provider)),
        model = Some(Creation.Model.lift.carried(model))
      )
    case Creator.Agent.RunModels(definition) =>
      Creation.Agent(
        kind = Creation.Agent.Runner.Model,
        definition = definition.map(Creation.Definition.lift.carried(_)),
        provider = None,
        model = None
      )
    case Creator.Agent.Code =>
      Creation.Agent(kind = Creation.Agent.Runner.Code, definition = None, provider = None, model = None)

  private def wire(surface: Creator.Surface): Creation.Surface = surface match
    case Creator.Surface.Rest     => Creation.Surface.Rest
    case Creator.Surface.Mcp      => Creation.Surface.Mcp
    case Creator.Surface.Cli      => Creation.Surface.Cli
    case Creator.Surface.Web      => Creation.Surface.Web
    case Creator.Surface.Internal => Creation.Surface.Internal

  def wire(status: Source.Status): WireSource.Status = status match
    case Source.Status.Foundational => WireSource.Status.Foundational
    case Source.Status.Current      => WireSource.Status.Current
    case Source.Status.Contested    => WireSource.Status.Contested
    case Source.Status.Superseded   => WireSource.Status.Superseded
    case Source.Status.Debunked     => WireSource.Status.Debunked
    case Source.Status.Retracted    => WireSource.Status.Retracted
    case Source.Status.Unassessed   => WireSource.Status.Unassessed

  private def wire(direction: Neighbor.Direction): WireEdge.Direction = direction match
    case Neighbor.Direction.In  => WireEdge.Direction.In
    case Neighbor.Direction.Out => WireEdge.Direction.Out

  def wire(kind: Edge.Kind): WireEdge.Kind = kind match
    case Edge.Kind.References      => WireEdge.Kind.References
    case Edge.Kind.Challenges      => WireEdge.Kind.Challenges
    case Edge.Kind.Refutes         => WireEdge.Kind.Refutes
    case Edge.Kind.Updates         => WireEdge.Kind.Updates
    case Edge.Kind.SupersededBy    => WireEdge.Kind.SupersededBy
    case Edge.Kind.Supersedes      => WireEdge.Kind.Supersedes
    case Edge.Kind.Confirms        => WireEdge.Kind.Confirms
    case Edge.Kind.Cites           => WireEdge.Kind.Cites
    case Edge.Kind.FoundationalFor => WireEdge.Kind.FoundationalFor
    case Edge.Kind.CompilationOf   => WireEdge.Kind.CompilationOf
    case Edge.Kind.ReviewOf        => WireEdge.Kind.ReviewOf
    case Edge.Kind.Verifies        => WireEdge.Kind.Verifies

  def kind(wireKind: WireEdge.Kind): Edge.Kind = wireKind match
    case WireEdge.Kind.References      => Edge.Kind.References
    case WireEdge.Kind.Challenges      => Edge.Kind.Challenges
    case WireEdge.Kind.Refutes         => Edge.Kind.Refutes
    case WireEdge.Kind.Updates         => Edge.Kind.Updates
    case WireEdge.Kind.SupersededBy    => Edge.Kind.SupersededBy
    case WireEdge.Kind.Supersedes      => Edge.Kind.Supersedes
    case WireEdge.Kind.Confirms        => Edge.Kind.Confirms
    case WireEdge.Kind.Cites           => Edge.Kind.Cites
    case WireEdge.Kind.FoundationalFor => Edge.Kind.FoundationalFor
    case WireEdge.Kind.CompilationOf   => Edge.Kind.CompilationOf
    case WireEdge.Kind.ReviewOf        => Edge.Kind.ReviewOf
    case WireEdge.Kind.Verifies        => Edge.Kind.Verifies
