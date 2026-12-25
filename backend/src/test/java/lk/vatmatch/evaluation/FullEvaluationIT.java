package lk.vatmatch.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * The full evaluation. It runs only with {@code mvnw verify -Pevaluate}. Without {@code -Dfinal} it
 * only prints. With {@code -Dfinal} it uses the final seeds and writes docs/benchmarks/. Nobody
 * runs that before the reviewer has passed the rules and the evaluation.
 */
@Tag("Q6")
@EnabledIfSystemProperty(named = "vatmatch.evaluate", matches = "true")
class FullEvaluationIT {

  @Test
  void runsTheFullEvaluation() throws Exception {
    boolean finalRun = Plan.asksForFinal(System.getProperty("final"));
    Plan plan = Plan.chosen(finalRun, System.getProperty("seeds"));
    var origin = Where.now();
    long started = System.nanoTime();
    Evaluation.Result run = Evaluation.run(plan, Evaluation.allFour());
    long seconds = (System.nanoTime() - started) / 1_000_000_000L;

    String md = ReportWriter.markdown(run, origin, finalRun);
    System.out.println(md);
    System.out.println("The run took " + seconds + " seconds.");
    if (finalRun) {
      ReportWriter.write(Path.of("..", "docs", "benchmarks"), md, ReportWriter.json(run, origin));
    }
    assertThat(run.invariants().allHold()).as("the always-true checks").isTrue();
  }
}
