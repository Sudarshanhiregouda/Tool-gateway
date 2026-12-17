package io.toolgate.search;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KeywordQueryTest {
    @Test
    void joinsDistinctWordsWithOr() {
        assertThat(KeywordQuery.orQuery("Log a bug in JIRA, jira please!")).isEqualTo("log | bug | in | jira | please");
    }

    @Test
    void dropsTsqueryOperatorsSoUserTextCannotBreakTheQuery() {
        assertThat(KeywordQuery.orQuery("a & b | !c ( ) :* 'd'")).isEmpty();
        assertThat(KeywordQuery.orQuery("ack & alert:* | (pagerduty)")).isEqualTo("ack | alert | pagerduty");
    }

    @Test
    void keepsNonLatinWordsAndNumbers() {
        assertThat(KeywordQuery.orQuery("ticket 214 ಕನ್ನಡ")).isEqualTo("ticket | 214 | ಕನ್ನಡ");
    }

    @Test
    void handlesNull() {
        assertThat(KeywordQuery.orQuery(null)).isEmpty();
    }
}
