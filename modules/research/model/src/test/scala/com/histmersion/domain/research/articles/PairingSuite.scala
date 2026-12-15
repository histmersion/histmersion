package com.histmersion
package domain.research.articles

import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.sources.Source

import munit.FunSuite

final class PairingSuite extends FunSuite:
  private def bachvarova: Citekey = Citekey("bachvarova2016_hittite")
  private def latacz: Citekey = Citekey("latacz2004_troy")
  private def west2011: Citekey = Citekey("west2011_making")
  private def west1997: Citekey = Citekey("west1997_helicon")
  private def kelly: Citekey = Citekey("kelly2021_gods")
  private def fantuzzi: Citekey = Citekey("fantuzzi2015_greek")
  private def ballesteros: Citekey = Citekey("ballesteros2024_naming")
  private def lord: Citekey = Citekey("lord1960_singer")
  private def burkert: Citekey = Citekey("burkert1992_orientalizing")
  private def kullmann: Citekey = Citekey("kullmann1999_memory")
  private def page: Citekey = Citekey("page1959_history")
  private def pache: Citekey = Citekey("pache2020_homerguide")
  private def alpha: Citekey = Citekey("a2000_x")

  private def link(from: Citekey, kind: Edge.Kind, to: Citekey): Cited.Graph.Link =
    Cited.Graph.Link(from = from, to = to, kind = kind)

  private def edges: Vector[Cited.Graph.Link] = Vector(
    link(from = bachvarova, kind = Edge.Kind.Challenges, to = burkert),
    link(from = bachvarova, kind = Edge.Kind.Challenges, to = latacz),
    link(from = bachvarova, kind = Edge.Kind.Challenges, to = west1997),
    link(from = ballesteros, kind = Edge.Kind.Challenges, to = lord),
    link(from = fantuzzi, kind = Edge.Kind.Challenges, to = west2011),
    link(from = kelly, kind = Edge.Kind.Challenges, to = bachvarova),
    link(from = latacz, kind = Edge.Kind.Challenges, to = kullmann),
    link(from = latacz, kind = Edge.Kind.Challenges, to = page),
    link(from = kelly, kind = Edge.Kind.References, to = lord)
  )

  private def work(citekey: Citekey, name: Pairing.Name, year: Year): (Citekey, Pairing.Work) =
    citekey -> Pairing.Work(citekey = citekey, names = Vector(name), year = Some(year))

  private def works: Map[Citekey, Pairing.Work] = Map(
    work(bachvarova, Pairing.Name("Bachvarova"), Year(2016L)),
    work(latacz, Pairing.Name("Latacz"), Year(2004L)),
    work(west2011, Pairing.Name("West"), Year(2011L)),
    work(west1997, Pairing.Name("West"), Year(1997L)),
    work(kelly, Pairing.Name("Kelly"), Year(2021L)),
    work(fantuzzi, Pairing.Name("Fantuzzi"), Year(2015L)),
    work(ballesteros, Pairing.Name("Ballesteros"), Year(2024L)),
    work(lord, Pairing.Name("Lord"), Year(1960L)),
    work(burkert, Pairing.Name("Burkert"), Year(1992L)),
    work(kullmann, Pairing.Name("Kullmann"), Year(1999L)),
    work(page, Pairing.Name("Page"), Year(1959L)),
    work(pache, Pairing.Name("Pache"), Year(2020L))
  )

  private def resolve: Article.Target -> Option[Citekey] = target => target.citekey.filter(works.contains)

  private def paired(body: Article.Body): Pairing = Pairing.of(body, resolve, edges, works)

  test("a work's names: the author word its citekey leads with, else the first author's surname; short names none"):
    def names(citekey: Citekey, authors: Source.Author*): Vector[Pairing.Name] =
      Pairing.Prose.names(citekey, authors.toVector)
    assertEquals(names(latacz, Source.Author("Joachim Latacz")), Vector(Pairing.Name("Latacz")))
    assertEquals(names(Citekey("drews1993_endbronze"), Source.Author("Drews Robert")), Vector(Pairing.Name("Drews")))
    assertEquals(names(Citekey("bjrn2024_twenty"), Source.Author("Rasmus Bjørn")), Vector(Pairing.Name("Bjørn")))
    assertEquals(
      names(kelly, Source.Author("Adrian Kelly"), Source.Author("Christopher Metcalf")),
      Vector(Pairing.Name("Kelly"))
    )
    assertEquals(names(Citekey("smith1987_dying"), Source.Author("Smith, Jonathan Z.")), Vector(Pairing.Name("Smith")))
    assertEquals(
      names(Citekey("iecor2025_dataset"), Source.Author("Cormac Anderson"), Source.Author("Matthew Scarborough")),
      Vector(Pairing.Name("Anderson"))
    )
    assertEquals(names(Citekey("zrgamma1975_kings"), Source.Author("Zrauthor, Ann")), Vector(Pairing.Name("Zrauthor")))
    assertEquals(names(Citekey("x2000_y")), Vector.empty)
    assertEquals(names(Citekey("li2000_y"), Source.Author("Li")), Vector.empty)

  test("the live Achilles excerpt: three paragraphs name the work they answer without citing it, all mechanical"):
    val hits = paired(PairingSuite.excerpt).hits
    assertEquals(
      hits.map(hit => (hit.cited, hit.missing, hit.named, hit.fix)),
      Vector(
        (bachvarova, latacz, Pairing.Name("Latacz"), Pairing.Fix.Mechanical),
        (kelly, bachvarova, Pairing.Name("Bachvarova"), Pairing.Fix.Mechanical),
        (fantuzzi, west2011, Pairing.Name("West"), Pairing.Fix.Mechanical)
      )
    )
    assertEquals(hits.map(_.edges).headOption, Some(Vector(link(from = bachvarova, Edge.Kind.Challenges, to = latacz))))
    assertEquals(
      hits.map(_.where).headOption,
      Some(Pairing.Where("Bachvarova (2016) directly challenges Latacz’s reconstruction of the"))
    )
    assert(!hits.exists(_.missing == ballesteros))

  test("the repair appends each missing citekey after its paragraph's last link and addresses every pair it cites"):
    val repair = paired(PairingSuite.excerpt).repaired(PairingSuite.excerpt)
    assertEquals(repair.applied.map(_.missing), Vector(latacz, bachvarova, west2011))
    assertEquals(repair.body.paragraphs.size, PairingSuite.excerpt.paragraphs.size)
    assertEquals(repair.body.paragraphs.map(_.first), PairingSuite.excerpt.paragraphs.map(_.first))
    assertEquals(paired(repair.body).hits, Vector.empty)
    val units = repair.body.paragraphs.map(_.text.targets.flatMap(resolve).toSet)
    val checklist = Critique.checklist(units, edges, Vector.empty, Map.empty)
    Vector((bachvarova, latacz), (kelly, bachvarova), (fantuzzi, west2011)).foreach { (critic, criticised) =>
      assertEquals(
        Critique.find(checklist, one = critic, other = criticised).map(_.state),
        Some(Critique.State.Addressed)
      )
    }
    assertEquals(
      Pairing(Vector.empty).repaired(PairingSuite.excerpt),
      Pairing.Repair(PairingSuite.excerpt, Vector.empty)
    )

  test("the repaired excerpt holds each added citekey right after the paragraph's last link"):
    val repaired = paired(PairingSuite.excerpt).repaired(PairingSuite.excerpt).body
    assertEquals(
      repaired,
      PairingSuite.excerptWith(
        latacz = Article.Body(" [[latacz2004_troy]]"),
        bachvarova = Article.Body(" [[bachvarova2016_hittite]]"),
        west = Article.Body(" [[west2011_making]]")
      )
    )

  private def westEdges: Vector[Cited.Graph.Link] = Vector(
    link(from = alpha, kind = Edge.Kind.Challenges, to = west1997),
    link(from = alpha, kind = Edge.Kind.Challenges, to = west2011)
  )

  private def westWorks: Map[Citekey, Pairing.Work] =
    Map(
      work(alpha, Pairing.Name("Alpha"), Year(2000L)),
      work(west1997, Pairing.Name("West"), Year(1997L)),
      work(west2011, Pairing.Name("West"), Year(2011L))
    )

  private def west(body: Article.Body, edges: Vector[Cited.Graph.Link]): Vector[Pairing.Hit] =
    Pairing.of(body, _.citekey, edges, westWorks).hits

  test("judged, not mechanical: a name two partners share, a name a cited work bears, a work cited nowhere else"):
    val shared = Article.Body(
      "Alpha answers West's reading [[a2000_x]].\n\nWest wrote twice [[west1997_helicon]] [[west2011_making]]."
    )
    assertEquals(
      west(shared, westEdges).map(hit => (hit.missing, hit.fix)),
      Vector((west1997, Pairing.Fix.Judged), (west2011, Pairing.Fix.Judged))
    )
    assertEquals(Pairing(west(shared, westEdges)).repaired(shared).applied, Vector.empty)
    val dated = Article.Body(
      "Alpha answers West (2011) on the date [[a2000_x]].\n\nWest wrote twice [[west1997_helicon]] [[west2011_making]]."
    )
    assertEquals(
      west(dated, westEdges).map(hit => (hit.missing, hit.fix)),
      Vector((west2011, Pairing.Fix.Mechanical))
    )
    val fresh = Article.Body("Alpha answers West (2011) on the date [[a2000_x]].")
    assertEquals(west(fresh, westEdges).map(hit => (hit.missing, hit.fix)), Vector((west2011, Pairing.Fix.Judged)))
    assertEquals(west(Article.Body("Alpha answers West's 1988 article [[a2000_x]]."), westEdges.take(1)), Vector.empty)
    val revised = Article.Body(
      "West revised his view [[west1997_helicon]].\n\nWest wrote twice [[west1997_helicon]] [[west2011_making]]."
    )
    assertEquals(
      west(revised, Vector(link(from = west1997, kind = Edge.Kind.Updates, to = west2011)))
        .map(hit => (hit.paragraph.first, hit.fix)),
      Vector((Article.Paragraph.Line.at(0), Pairing.Fix.Judged))
    )

  test("the name's evidence: the right year beside it is strong, another year is a conflict, no year is weak"):
    val prose = Pairing.Prose.read(Article.Body("West (2011) and West, 1997, and Wester and West again [[a2000_x]]"))
    assertEquals(Pairing.Prose.mention(prose, Pairing.Name("West"), Some(Year(2011L))), Some(Pairing.Mention.Strong))
    assertEquals(Pairing.Prose.mention(prose, Pairing.Name("West"), Some(Year(2005L))), Some(Pairing.Mention.Weak))
    val dated = Pairing.Prose.read(Article.Body("Only West (1988) here."))
    assertEquals(Pairing.Prose.mention(dated, Pairing.Name("West"), Some(Year(2011L))), Some(Pairing.Mention.Conflict))
    assertEquals(Pairing.Prose.mention(dated, Pairing.Name("Wes"), Some(Year(2011L))), None)
    assertEquals(Pairing.Prose.mention(dated, Pairing.Name("Page"), None), None)

  test("a CRLF body is repaired in place and keeps its line endings; a paragraph without a link is left alone"):
    val body = Article.Body(
      "Alpha answers West (2011) on the date [[a2000_x]].\r\n\r\nWest wrote twice [[west1997_helicon]] [[west2011_making]]."
    )
    val repair = Pairing(west(body, westEdges)).repaired(body)
    assertEquals(
      repair.body,
      Article.Body(
        "Alpha answers West (2011) on the date [[a2000_x]] [[west2011_making]].\r\n\r\nWest wrote twice [[west1997_helicon]] [[west2011_making]]."
      )
    )
    assertEquals(repair.applied.map(_.missing), Vector(west2011))

object PairingSuite:
  def excerpt: Article.Body = excerptWith(Article.Body(""), Article.Body(""), Article.Body(""))

  def excerptWith(latacz: Article.Body, bachvarova: Article.Body, west: Article.Body): Article.Body =
    Article.Body.joined(
      Vector(
        Article.Body(
          """# Achilles (excerpt)

Latacz (2004) argues against an Aeolian origin for this material. The target of his argument is West's 1988 article, which placed the coining of the phrase "away to sacred Ilios" after the Aeolian migration to Lesbos [[latacz2004_troy]]. Citing Nigel Spencer's archaeology, Latacz dates Greek settlement of Lesbos no earlier than 1050 BCE. The *Iliad* has Achilles sack Lesbos as part of Priam's realm, and Latacz argues that this "cannot derive from a time when Lesbos was already part of Greece", so the material predates 1050 BCE [[latacz2004_troy]]. He does not deny an Aeolian stage. He quotes Richard Janko (1992) that "Achilleus is an Aeolian hero" and that Aeolian bards "recited tales about a war at Troy", and reports the dialectologists' view that Aeolian may continue the speech of the Mycenaeans. His disagreement with West is over date: on his reading the Lesbos material was already in bardic poetry on the Greek mainland before 1050 BCE [[latacz2004_troy]]. West restated the Aeolian derivation in 2011, seven years after Latacz's English edition [[west2011_making]]. The Cambridge Guide calls the traditions of Achilles' activities in the Troad outside Troy "a complex set", to which the *Iliad* alludes as well-known stories [[pache2020_homerguide]].

Bachvarova (2016) directly challenges Latacz’s reconstruction of the poem’s political geography. She accepts some Bronze-Age reminiscences and calls his comparison of Eutresis and Eleon in the Catalogue of Ships—the list of Greek contingents and places in *Iliad* 2 [[pache2020_homerguide]]—with Theban Linear B place names particularly cogent. She also explicitly considers Achilles’ account of Lesbos as Priam’s territory. But an intended picture of Anatolia before Greek migration is not, in her argument, an accurate survival of its political situation. After Hittite intervention at Miletus, architecture, pottery, and cult still indicate a Mycenaean identity; loss of political control did not entail disappearance of those inhabitants. Ephesus mattered in Mycenaean–Anatolian relations but is absent from the *Iliad*, an omission she tentatively relates to later rivalry with Miletus. Her objection concerns repeated reworking of cultural memory; it does not prove that no historical Achilles existed. [[bachvarova2016_hittite]]"""
        ),
        latacz,
        Article.Body(
          """

The performance premise itself needs qualification. Amir Gilan, in Kelly and Metcalf’s edited volume (2021), calls many of Bachvarova’s proposed cultic settings conjectural because the evidence is fragmentary and circumstantial. Cult singing is well attested, but direct evidence for epic poets is sparse, and a text called a “song” does not by itself establish a particular performance. Gilan nevertheless identifies the Song of the Deeds of the Sea at the festival of Mount Hazzi as compelling evidence for narrative song in ritual and discusses further positive evidence. His criticism limits what can be reconstructed about performance; it is not a rejection of all Anatolian transmission. [[kelly2021_gods]]"""
        ),
        bachvarova,
        Article.Body(
          """

Kullmann (2015) challenges a different part of West’s reconstruction: his proposed *Ur-Iliad*, an earlier version extending to Achilles’ death, from which the *Aethiopis* supposedly borrowed. Kullmann instead argues that the *Iliad* drew on the Memnon story, including Antilochus’ death, divine armour, and the weighing of heroes’ fates. His narrative evidence includes the weighing before Hector’s death: Zeus has already decided the outcome, and Hector lacks Achilles’ divine parentage. In the Memnon story, by contrast, both opponents have divine mothers. Kullmann also points to Antilochus’ characterization, chariot incidents, and the awkward archery contest as traces of that older story. He argues that West’s reversal requires unsupported changes to an earlier version of the poem. This dispute concerns the direction of narrative borrowing, not the Embassy’s dual forms. [[fantuzzi2015_greek]]"""
        ),
        west,
        Article.Body(
          """

Lord’s *The Singer of Tales* (1960) adds a specific plot model. He reads the *Iliad* and *Odyssey* as stories of an absence that devastates those close to the absent hero, followed by a return that sets matters right. For Achilles, Patroclus enters battle as his double, wearing his armour, and returns the withdrawn warrior to the action by proxy. Lord also compares loss of a companion, disguise, contests, and renewed union with a woman. This is more specific than the general claim that Homer composed with traditional formulas. [[lord1960_singer]]

## Disagreements

See above [[latacz2004_troy]].

## Open questions

Open [[lord1960_singer]].
"""
        )
      )
    )
