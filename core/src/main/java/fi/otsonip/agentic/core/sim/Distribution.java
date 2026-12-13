package fi.otsonip.agentic.core.sim;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * A sampling distribution for a node's duration (or cost).
 *
 * <p>Declared in the graph as {@code {"type":"triangular","params":{"min":14,"mode":21,"max":42}}}.
 * All sampling is a pure function of {@link DeterministicRng}, so the same seed always produces
 * the same sample vector.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = Distribution.Fixed.class, name = "fixed"),
        @JsonSubTypes.Type(value = Distribution.Uniform.class, name = "uniform"),
        @JsonSubTypes.Type(value = Distribution.Triangular.class, name = "triangular"),
        @JsonSubTypes.Type(value = Distribution.Normal.class, name = "normal"),
        @JsonSubTypes.Type(value = Distribution.LogNormal.class, name = "lognormal")
})
public sealed interface Distribution
        permits Distribution.Fixed, Distribution.Uniform, Distribution.Triangular,
        Distribution.Normal, Distribution.LogNormal {

    /** Draws one sample. Implementations must not keep mutable state. */
    double sample(DeterministicRng rng);

    /** Mean of the distribution, used only for reporting/sanity checks. */
    double mean();

    record Fixed(double value) implements Distribution {
        @Override
        public double sample(DeterministicRng rng) {
            return value;
        }

        @Override
        public double mean() {
            return value;
        }
    }

    record Uniform(double min, double max) implements Distribution {
        @Override
        public double sample(DeterministicRng rng) {
            return min + rng.nextDouble() * (max - min);
        }

        @Override
        public double mean() {
            return (min + max) / 2.0;
        }
    }

    /** Three-point estimate: the default for human/LLM supplied process durations. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Triangular(double min, double mode, double max) implements Distribution {
        public Triangular {
            if (!(min <= mode && mode <= max)) {
                throw new IllegalArgumentException(
                        "triangular requires min <= mode <= max, got " + min + "/" + mode + "/" + max);
            }
        }

        @Override
        public double sample(DeterministicRng rng) {
            double u = rng.nextDouble();
            double range = max - min;
            if (range <= 0.0) {
                return min;
            }
            double c = (mode - min) / range;
            if (u < c) {
                return min + StrictMath.sqrt(u * range * (mode - min));
            }
            return max - StrictMath.sqrt((1.0 - u) * range * (max - mode));
        }

        @Override
        public double mean() {
            return (min + mode + max) / 3.0;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Normal(double mean, double sd) implements Distribution {
        @Override
        public double sample(DeterministicRng rng) {
            return mean + sd * rng.nextGaussian();
        }

        @Override
        public double mean() {
            return mean;
        }
    }

    /** Multiplicative noise: the natural model for durations that can only be positive. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record LogNormal(double mu, double sigma) implements Distribution {
        @Override
        public double sample(DeterministicRng rng) {
            return StrictMath.exp(mu + sigma * rng.nextGaussian());
        }

        @Override
        public double mean() {
            return StrictMath.exp(mu + sigma * sigma / 2.0);
        }

        /** Convenience: build from the median and a multiplicative sigma (in log space). */
        public static LogNormal ofMedian(double median, double sigma) {
            return new LogNormal(StrictMath.log(median), sigma);
        }
    }
}
