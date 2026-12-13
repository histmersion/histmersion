package sample

trait Searching:
  def read: Searching.Limit

object Searching:
  class Limit

class Other extends Searching:
  def read: Searching.Limit = new Searching.Limit
  val recorded = "CandidateSearching"
  val CandidateSearchingExtra = 1
