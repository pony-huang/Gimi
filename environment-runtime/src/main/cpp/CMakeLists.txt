cmake_minimum_required(VERSION 3.22.1)
project(gimi_runtime_terminal LANGUAGES C)

# Termux v0.118.0 terminal-emulator JNI, built alongside the matching Java classes.
add_library(termux SHARED termux.c)
target_link_options(termux PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,-z,common-page-size=16384"
)
