package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place

import scala.math.*

private[events] object Geodesy:
  private val major = 6378.137
  private def flattening: Double = 1.0 / 298.257223563
  private def minor: Double = major * (1.0 - flattening)

  def distance(from: Place.Point, to: Place.Point): Event.FindingRef.Km =
    val lat1 = toRadians(Place.Lat.rawOf(from.lat))
    val lat2 = toRadians(Place.Lat.rawOf(to.lat))
    val longitude = angle(toRadians(Place.Lon.rawOf(to.lon) - Place.Lon.rawOf(from.lon)))
    val u1 = atan((1.0 - flattening) * tan(lat1))
    val u2 = atan((1.0 - flattening) * tan(lat2))
    val su1 = sin(u1)
    val su2 = sin(u2)
    val cu1 = cos(u1)
    val cu2 = cos(u2)

    def terms(lambda: Double): (Double, Double, Double, Double, Double) =
      val ss = hypot(cu2 * sin(lambda), cu1 * su2 - su1 * cu2 * cos(lambda))
      val cs = su1 * su2 + cu1 * cu2 * cos(lambda)
      val sigma = atan2(ss, cs)
      val sa = if ss == 0.0 then 0.0 else cu1 * cu2 * sin(lambda) / ss
      val ca2 = (1.0 - sa * sa).max(0.0)
      val cm = if ca2 < 1e-24 then 0.0 else cs - 2.0 * su1 * su2 / ca2
      (ss, cs, sigma, ca2, cm)

    var lambda = longitude
    var change = Double.PositiveInfinity
    var iteration = 0
    while iteration < 100 && change > 1e-13 do
      val (ss, cs, sigma, ca2, cm) = terms(lambda)
      val sa = if ss == 0.0 then 0.0 else cu1 * cu2 * sin(lambda) / ss
      val c = flattening / 16.0 * ca2 * (4.0 + flattening * (4.0 - 3.0 * ca2))
      val next = longitude + (1.0 - c) * flattening * sa *
        (sigma + c * ss * (cm + c * cs * (-1.0 + 2.0 * cm * cm)))
      change = abs(next - lambda)
      lambda = next
      iteration += 1
    val (ss, cs, sigma, ca2, cm) = terms(lambda)
    val result =
      if change <= 1e-13 && !(ss < 1e-14 && cs < 0.0) then
        val (a, b) = series(ca2)
        minor * a * (sigma - correction(b = b, ss = ss, cs = cs, cm = cm))
      else inverseByShooting(from = lat1, to = lat2, longitude = longitude)
    Event.FindingRef.Km.lifted(result)

  private def angle(value: Double): Double = atan2(sin(value), cos(value))

  private def series(cosSquared: Double): (Double, Double) =
    val u = cosSquared * (major * major - minor * minor) / (minor * minor)
    val a = 1.0 + u / 16384.0 * (4096.0 + u * (-768.0 + u * (320.0 - 175.0 * u)))
    val b = u / 1024.0 * (256.0 + u * (-128.0 + u * (74.0 - 47.0 * u)))
    (a, b)

  private def correction(b: Double, ss: Double, cs: Double, cm: Double): Double =
    b * ss * (cm + b / 4.0 *
      (cs * (-1.0 + 2.0 * cm * cm) - b / 6.0 * cm * (-3.0 + 4.0 * ss * ss) * (-3.0 + 4.0 * cm * cm)))

  private def direct(latitude: Double, bearing: Double, distance: Double): (Double, Double) =
    val u = atan((1.0 - flattening) * tan(latitude))
    val su = sin(u)
    val cu = cos(u)
    val sa = cu * sin(bearing)
    val ca2 = 1.0 - sa * sa
    val sigma1 = atan2(tan(u), cos(bearing))
    val (a, b) = series(ca2)
    val base = distance / (minor * a)
    var sigma = base
    var change = Double.PositiveInfinity
    var iteration = 0
    while change > 1e-14 && iteration < 30 do
      val next = base + correction(b = b, ss = sin(sigma), cs = cos(sigma), cm = cos(2.0 * sigma1 + sigma))
      change = abs(next - sigma)
      sigma = next
      iteration += 1
    val ss = sin(sigma)
    val cs = cos(sigma)
    val cm = cos(2.0 * sigma1 + sigma)
    val t = su * ss - cu * cs * cos(bearing)
    val lat = atan2(su * cs + cu * ss * cos(bearing), (1.0 - flattening) * hypot(sa, t))
    val lambda = atan2(ss * sin(bearing), cu * cs - su * ss * cos(bearing))
    val c = flattening / 16.0 * ca2 * (4.0 + flattening * (4.0 - 3.0 * ca2))
    val lon = lambda - (1.0 - c) * flattening * sa *
      (sigma + c * ss * (cm + c * cs * (-1.0 + 2.0 * cm * cm)))
    (lat, angle(lon))

  private def inverseByShooting(from: Double, to: Double, longitude: Double): Double =
    val angular = atan2(
      hypot(cos(to) * sin(longitude), cos(from) * sin(to) - sin(from) * cos(to) * cos(longitude)),
      sin(from) * sin(to) + cos(from) * cos(to) * cos(longitude)
    )
    val initial = angular * (2.0 * major + minor) / 3.0
    val candidates = (0 until 16).flatMap { index =>
      var bearing = index.toDouble * Pi / 8.0
      var distance = initial
      var residual = Double.PositiveInfinity
      var iteration = 0
      while iteration < 40 && residual > 1e-12 do
        val (lat, lon) = direct(latitude = from, bearing = bearing, distance = distance)
        val r1 = lat - to
        val r2 = angle(lon - longitude)
        residual = hypot(r1, r2)
        val (latA, lonA) = direct(latitude = from, bearing = bearing + 1e-5, distance = distance)
        val (latD, lonD) = direct(latitude = from, bearing = bearing, distance = distance + 1e-3)
        val aa = (latA - lat) / 1e-5
        val ba = angle(lonA - lon) / 1e-5
        val ad = (latD - lat) / 1e-3
        val bd = angle(lonD - lon) / 1e-3
        val determinant = aa * bd - ad * ba
        if abs(determinant) > 1e-18 then
          val db = (bd * r1 - ad * r2) / determinant
          val dd = (-ba * r1 + aa * r2) / determinant
          var fraction = 1.0
          var improved = false
          while fraction >= 1.0 / 1024.0 && !improved do
            val trialBearing = angle(bearing - fraction * db)
            val trialDistance = distance - fraction * dd
            val trial = direct(latitude = from, bearing = trialBearing, distance = trialDistance)
            if trialDistance >= 0.0 && trialDistance <= Pi * major &&
              hypot(trial._1 - to, angle(trial._2 - longitude)) < residual
            then
              bearing = trialBearing
              distance = trialDistance
              improved = true
            else fraction /= 2.0
          if !improved then iteration = 40
        else iteration = 40
        iteration += 1
      val endpoint = direct(latitude = from, bearing = bearing, distance = distance)
      Option.when(hypot(endpoint._1 - to, angle(endpoint._2 - longitude)) <= 1e-10)(distance)
    }
    candidates.minOption.getOrElse(throw ArithmeticException("ellipsoid inverse did not converge"))
