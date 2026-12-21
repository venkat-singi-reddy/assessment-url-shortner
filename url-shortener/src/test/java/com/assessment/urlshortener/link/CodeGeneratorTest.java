package com.assessment.urlshortener.link;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class CodeGeneratorTest {

    @Test
    void producesDistinctBase62Codes() {
        var codes = Stream.generate(new CodeGenerator()::next).limit(10_000).toList();

        assertThat(codes).allMatch(code -> code.matches("[0-9A-Za-z]{7}")).doesNotHaveDuplicates();
    }
}
