package com.histmersion
package web.library

import web.kernel.request.Fetcher

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class AddFormsLawSuite extends FunSuite:
  test("an item in the usual shape gives its authors, title, year and the DOI of its own slot"):
    val reference = ItemReference.parse(
      "Anthony, D. W., The Horse, the Wheel, and Language (Princeton UP, 2007; 10.1515/9781400831104) — " +
        "found through a review, doi 10.9999/other"
    )
    assertEquals(reference.authors, Vector("D. W. Anthony"))
    assertEquals(reference.title, Some("The Horse, the Wheel, and Language"))
    assertEquals(reference.year, Some(2007))
    assertEquals(reference.doi, Some("10.1515/9781400831104"))
    assertEquals(reference.citekey, Some("anthony2007_horse"))

  test("an author-year item gives its title and the DOI in its venue"):
    val reference = ItemReference.parse("Renfrew, C. 1987. 'Archaeology and Language', CUP, 10.1017/abc.")
    assertEquals(reference.title, Some("Archaeology and Language"))
    assertEquals(reference.year, Some(1987))
    assertEquals(reference.doi, Some("10.1017/abc"))

  test("names joined by & are each an author, and an editor mark is dropped"):
    val reference = ItemReference.parse("Smith & Jones (eds.), Bronze Age Trade (Brill, 2010)")
    assertEquals(reference.authors, Vector("Smith", "Jones"))
    assertEquals(reference.title, Some("Bronze Age Trade"))

  test("a citekey suggested from a file name is lower case, ASCII and starts with a letter"):
    assertEquals(ItemReference.suggested("Anthony 2007 - The Horse.pdf"), Some("anthony_2007_the_horse"))
    assertEquals(ItemReference.suggested("1.pdf"), None)
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.asciiPrintableStr) { name =>
        ItemReference
          .suggested(name)
          .forall(key => key.matches("[a-z][a-z0-9_]*") && key.length <= 60 && !key.endsWith("_"))
      }
    )
    assert(result.passed, result.status.toString)

  test("the picker names an item by its id"):
    assertEquals(ItemReference.label(id = "42", text = "**Smith**, A book\nmore", max = 110), "#42 Smith, A book")
    assertEquals(ItemReference.picked("#42 Smith, A book"), Some(42))
    assertEquals(ItemReference.picked("Smith"), None)

  test("an item fills only what the reader has not typed"):
    def kept(mine: String, previous: Option[String], suggested: Option[String], filled: Option[String]): String =
      UploadForm.kept(mine = mine, previous = previous, suggested = suggested, filled = filled)
    assertEquals(kept(mine = "", previous = None, suggested = None, filled = Some("item")), "item")
    assertEquals(kept(mine = "mine", previous = None, suggested = None, filled = Some("item")), "mine")
    assertEquals(kept(mine = "file", previous = None, suggested = Some("file"), filled = Some("item")), "item")
    assertEquals(kept(mine = "earlier", previous = Some("earlier"), suggested = None, filled = Some("item")), "item")
    assertEquals(kept(mine = "mine", previous = None, suggested = None, filled = None), "mine")

  test("authors split on semicolons and a DOI loses its resolver"):
    assertEquals(UploadForm.authors(" A ; ;B"), Vector("A", "B"))
    assertEquals(UploadForm.doi(" https://doi.org/10.1/x "), "10.1/x")
    assertEquals(DoiForm.identifier("doi: 10.1/x"), "10.1/x")
    assertEquals(DoiForm.identifier("https://dx.doi.org/10.1/x"), "10.1/x")
    assertEquals(DoiForm.identifier("arxiv:2101.01234"), "arxiv:2101.01234")

  test("an upload under way reads as the share sent, in whole percent"):
    assertEquals(UploadForm.uploading(Fetcher.Share.of(sent = 2, total = 3)), "uploading 67%")
    assertEquals(UploadForm.uploading(Fetcher.Share.of(sent = 0, total = 3)), "uploading 0%")

  test("a file size reads in kB or MB"):
    assertEquals(UploadForm.size(1_400_000), "1.4 MB")
    assertEquals(UploadForm.size(820_000), "820 kB")
    assertEquals(UploadForm.size(10), "1 kB")
