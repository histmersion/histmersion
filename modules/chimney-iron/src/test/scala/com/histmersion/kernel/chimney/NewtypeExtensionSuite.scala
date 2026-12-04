package com.histmersion.kernel.chimney

import com.histmersion.kernel.chimney.model.Model
import com.histmersion.kernel.chimney.wire.Wire
import io.scalaland.chimney.dsl.*
import munit.FunSuite

final class NewtypeExtensionSuite extends FunSuite:
  test("a constrained newtype becomes the Pure newtype of the same name without a check"):
    assertEquals(Model.Citekey("homer").transformInto[Wire.Citekey], Wire.Citekey("homer"))
    val entry = Model.Entry(Model.Citekey("homer"), Model.Year(-750))
    assertEquals(entry.transformInto[Wire.Entry], Wire.Entry(Wire.Citekey("homer"), Wire.Year(-750)))

  test("a Pure newtype becomes the constrained one of the same name through the target's check"):
    val accepted = Wire.Entry(Wire.Citekey("homer"), Wire.Year(-750)).transformIntoPartial[Model.Entry]
    assertEquals(accepted.asOption, Some(Model.Entry(Model.Citekey("homer"), Model.Year(-750))))

  test("every refusal is kept, each naming its field and its newtype"):
    val refused = Wire.Entry(Wire.Citekey("Homer"), Wire.Year(0)).transformIntoPartial[Model.Entry]
    val errors = refused.asErrorPathMessageStrings.toList
    assertEquals(errors.map(_._1), List("citekey", "year"))
    assert(errors.map(_._2).forall(message => message.startsWith("Citekey:") || message.startsWith("Year:")), errors)

  test("same-named newtypes with different constraints do not convert without a check"):
    val errors = compileErrors("Model.Tag(\"odyssey\").transformInto[Wire.Tag]")
    assert(errors.contains("different constraints"), errors)

  test("differently named newtypes are not converted, even over the same base"):
    val errors = compileErrors("Model.Citekey(\"homer\").transformInto[Wire.Title]")
    assert(errors.nonEmpty, errors)
