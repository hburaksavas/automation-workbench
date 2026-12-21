Feature: Customer area
  @pilot
  Scenario: Open balance
    When I open the balance
    Then my balance is displayed

  Scenario: Existing help
    Then help is available
