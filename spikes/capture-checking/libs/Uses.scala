package spike.kernel

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.augustnagro.magnum.DbCodec

import spike.kernel.boundary.NewtypeInstances
import spike.kernel.boundary.NewtypeInstances.given

object Uses:
  val hattusa: Citekey = Citekey("hattusa_1990")
  val year: Year = Year(-1274L)
  val citekeyCodec: JsonValueCodec[Citekey] = NewtypeInstances.codec(Citekey)
  val yearColumn: DbCodec[Year] = NewtypeInstances.column(Year)
  def same(a: Citekey, b: Citekey): Boolean = a == b
