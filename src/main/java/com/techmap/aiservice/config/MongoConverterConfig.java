package com.techmap.aiservice.config;

import com.techmap.aiservice.enums.GenerationJobStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;

import java.util.Arrays;

@Configuration
public class MongoConverterConfig {

    @Bean
    public MongoCustomConversions mongoCustomConversions() {
        return new MongoCustomConversions(Arrays.asList(
                new StringToGenerationJobStatusConverter()
        ));
    }

    @org.springframework.data.convert.ReadingConverter
    static class StringToGenerationJobStatusConverter implements Converter<String, GenerationJobStatus> {
        @Override
        public GenerationJobStatus convert(String source) {
            return GenerationJobStatus.fromValue(source);
        }
    }
}
