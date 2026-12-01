package com.fermapp.api

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

/** Entry point of the FermApp API. */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
class FermAppApplication {

    companion object {
        // In the companion, so the main class stays com.fermapp.api.FermAppApplication.
        @JvmStatic
        fun main(args: Array<String>) {
            runApplication<FermAppApplication>(*args)
        }
    }
}
