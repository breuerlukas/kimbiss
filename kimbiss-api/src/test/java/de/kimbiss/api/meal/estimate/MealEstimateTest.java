package de.kimbiss.api.meal.estimate;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

/** Of three runs on one photo, the outliers on either side must not win. */
final class MealEstimateTest {
  private static MealEstimate estimate(double kcal) {
    return MealEstimate.create("Toast",
      List.of(MealEstimateItem.create("Toast", 100, 40, 5, 8, kcal)));
  }

  @Test
  void keepsTheMiddleRun() {
    var middle = estimate(300);
    Assertions.assertSame(middle,
      MealEstimate.median(List.of(estimate(450), middle, estimate(200))));
  }

  @Test
  void keepsTheLowerMiddleOfTwoAndTheOnlyOne() {
    var lower = estimate(250);
    Assertions.assertSame(lower, MealEstimate.median(List.of(estimate(300), lower)));
    Assertions.assertSame(lower, MealEstimate.median(List.of(lower)));
  }
}
