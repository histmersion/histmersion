package sample

trait CandidateSearching:
  def read: CandidateSearching.Limit

object CandidateSearching:
  class Limit

class Other extends CandidateSearching:
  def read: CandidateSearching.Limit = new CandidateSearching.Limit
  val recorded = "CandidateSearching"
  val CandidateSearchingExtra = 1
