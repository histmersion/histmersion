package spike.hello

import spike.kernel.verified.time.{AstronomicalYear, Int8Range, Period}

@main def verifiedHello(): Unit =
  val start = AstronomicalYear.fromHistorical(-1274L).get
  val end = AstronomicalYear.fromHistorical(-1180L).get
  val period = Period.from(start, end).get
  val range = Int8Range.encode(period)
  println(s"[${range.lower}, ${range.upper}) round-trips: ${Int8Range.roundTrips(period)}")
