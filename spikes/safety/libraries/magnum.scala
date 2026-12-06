package safety.library.magnumprobe

import com.augustnagro.magnum.{sql, DbCodec, Frag}

final case class Row(name: String, year: Long) derives DbCodec

object MagnumProbe:
  def query(name: String): Frag = sql"SELECT name, year FROM source WHERE name = $name"
