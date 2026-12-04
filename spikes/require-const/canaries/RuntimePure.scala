package spike.use

import spike.kernel.*

object RuntimePure:
  def wrap(raw: String): Title = Title(raw)
