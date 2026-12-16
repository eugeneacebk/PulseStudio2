cmake_minimum_required(VERSION 3.22.1)
project("pulsestudio")

find_package(oboe REQUIRED CONFIG)

add_library(pulsestudio SHARED
        native-lib.cpp
        AudioEngine.cpp)

target_link_libraries(pulsestudio
        log
        oboe::oboe)
