# Built as a subdirectory of OrcaSlicer/src via -DORCA_MOBILE_EXTRA_DIR=<this dir>
set(_pk_src
    ${CMAKE_CURRENT_LIST_DIR}/pocketknife.cpp
    ${CMAKE_CURRENT_LIST_DIR}/pk_flush.cpp
    ${CMAKE_CURRENT_LIST_DIR}/pk_paint.cpp
    ${CMAKE_CURRENT_LIST_DIR}/pk_paint_codec.cpp
    ${CMAKE_CURRENT_LIST_DIR}/nanosvg_impl.cpp
)
if (ANDROID)
    list(APPEND _pk_src ${CMAKE_CURRENT_LIST_DIR}/pocketknife_jni.cpp)
endif ()

add_library(pocketknife SHARED ${_pk_src})
if (ANDROID)
    # Before libslic3r (and so before OpenCV's bundled libjpeg-turbo), see the ANDROID block below.
    # CMAKE_PREFIX_PATH can be a list (the deps dir first, then the NDK sysroot): use the first entry.
    list(GET CMAKE_PREFIX_PATH 0 PK_DEPS_PREFIX)
    find_library(PK_DEPS_JPEG_FIRST NAMES libjpeg.a PATHS ${PK_DEPS_PREFIX}/lib NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH REQUIRED)
    target_link_libraries(pocketknife PRIVATE ${PK_DEPS_JPEG_FIRST})
endif ()
target_link_libraries(pocketknife PRIVATE libslic3r)
target_include_directories(pocketknife PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../src ${CMAKE_BINARY_DIR}/src)
set_target_properties(pocketknife PROPERTIES
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN ON
)

if (ANDROID)
    # The OpenCV Android SDK bundles its own libjpeg-turbo (3rdparty/liblibjpeg-turbo.a, other JPEG_LIB_VERSION). lld takes the first
    # archive that defines a symbol, and OpenCV's came first: Orca's JPG thumbnail encoder (built against the deps' jpeglib.h) then hit
    # "Wrong JPEG library version" and libjpeg's error_exit() quit the app. The deps' libjpeg goes first.
    target_link_libraries(pocketknife PRIVATE log)
    target_link_options(pocketknife PRIVATE
        -Wl,-z,max-page-size=16384
        -Wl,--gc-sections
        -Wl,--version-script=${CMAKE_CURRENT_LIST_DIR}/exports.map
    )
elseif (IOS)
    target_link_libraries(pocketknife PRIVATE iconv)
    set_target_properties(pocketknife PROPERTIES
        FRAMEWORK TRUE
        OUTPUT_NAME PocketKnife
        MACOSX_FRAMEWORK_IDENTIFIER de.crysxd.pocketknife.engine
        MACOSX_FRAMEWORK_BUNDLE_VERSION 1
        MACOSX_FRAMEWORK_SHORT_VERSION_STRING 0.1
        PUBLIC_HEADER ${CMAKE_CURRENT_LIST_DIR}/pocketknife.h
        INSTALL_NAME_DIR "@rpath"
        BUILD_WITH_INSTALL_NAME_DIR ON
        XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED NO
    )
    target_link_options(pocketknife PRIVATE
        -Wl,-dead_strip
        -Wl,-exported_symbols_list,${CMAKE_CURRENT_LIST_DIR}/exports.txt
    )
endif ()

# Dev-only host tool (not part of the app): dumps Orca's option definitions. Build with `ninja pk_dump_options`.
if (IOS)
    add_executable(pk_dump_options EXCLUDE_FROM_ALL ${CMAKE_CURRENT_LIST_DIR}/tools/dump_options.cpp ${CMAKE_CURRENT_LIST_DIR}/nanosvg_impl.cpp)
    target_link_libraries(pk_dump_options PRIVATE libslic3r iconv)
    target_include_directories(pk_dump_options PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../src ${CMAKE_BINARY_DIR}/src)
endif ()

# Dev-only host tool: dumps Orca's flattened config for fixed presets (ground truth for the Kotlin flattener). `ninja pk_dump_presets`.
if (IOS)
    add_executable(pk_dump_presets EXCLUDE_FROM_ALL ${CMAKE_CURRENT_LIST_DIR}/tools/dump_presets.cpp ${CMAKE_CURRENT_LIST_DIR}/nanosvg_impl.cpp)
    target_link_libraries(pk_dump_presets PRIVATE libslic3r iconv)
    target_include_directories(pk_dump_presets PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../src ${CMAKE_BINARY_DIR}/src)
endif ()

# Dev-only host tool: slices a plate file with pk_slice_plate (multi-colour). `ninja pk_plate_slice`.
if (IOS)
    add_executable(pk_plate_slice EXCLUDE_FROM_ALL ${CMAKE_CURRENT_LIST_DIR}/tools/plate_slice.cpp ${CMAKE_CURRENT_LIST_DIR}/pocketknife.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_flush.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint_codec.cpp ${CMAKE_CURRENT_LIST_DIR}/nanosvg_impl.cpp)
    target_link_libraries(pk_plate_slice PRIVATE libslic3r iconv)
    target_include_directories(pk_plate_slice PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../src ${CMAKE_BINARY_DIR}/src)
endif ()

# Dev-only host tool: paint session benchmark. `ninja pk_paint_bench`, run in the iOS simulator.
if (IOS)
    add_executable(pk_paint_bench EXCLUDE_FROM_ALL ${CMAKE_CURRENT_LIST_DIR}/tools/paint_bench.cpp ${CMAKE_CURRENT_LIST_DIR}/pocketknife.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_flush.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint_codec.cpp ${CMAKE_CURRENT_LIST_DIR}/nanosvg_impl.cpp)
    target_link_libraries(pk_paint_bench PRIVATE libslic3r iconv)
    target_include_directories(pk_paint_bench PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../src ${CMAKE_BINARY_DIR}/src)
endif ()

# Dev-only host tool: colour painting benchmark. `ninja pk_color_paint_bench`, run in the iOS simulator.
if (IOS)
    add_executable(pk_color_paint_bench EXCLUDE_FROM_ALL ${CMAKE_CURRENT_LIST_DIR}/tools/color_paint_bench.cpp ${CMAKE_CURRENT_LIST_DIR}/pocketknife.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_flush.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint_codec.cpp ${CMAKE_CURRENT_LIST_DIR}/nanosvg_impl.cpp)
    target_link_libraries(pk_color_paint_bench PRIVATE libslic3r iconv)
    target_include_directories(pk_color_paint_bench PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../src ${CMAKE_BINARY_DIR}/src)
endif ()

# Dev-only host tool: multi-plate 3MF round trip (multi-plate spec AC23 / AC24). `ninja pk_threemf_plates_check`, run in the iOS simulator.
if (IOS)
    add_executable(pk_threemf_plates_check EXCLUDE_FROM_ALL ${CMAKE_CURRENT_LIST_DIR}/tools/threemf_plates_check.cpp ${CMAKE_CURRENT_LIST_DIR}/pocketknife.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_flush.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint_codec.cpp ${CMAKE_CURRENT_LIST_DIR}/nanosvg_impl.cpp)
    target_link_libraries(pk_threemf_plates_check PRIVATE libslic3r iconv)
    target_include_directories(pk_threemf_plates_check PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../src ${CMAKE_BINARY_DIR}/src)
endif ()

# Dev-only host tool: runs pk_arrange scenarios (feasibility check). `ninja pk_arrange_check`, run in the iOS simulator.
if (IOS)
    add_executable(pk_arrange_check EXCLUDE_FROM_ALL ${CMAKE_CURRENT_LIST_DIR}/tools/arrange_check.cpp ${CMAKE_CURRENT_LIST_DIR}/pocketknife.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_flush.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint.cpp ${CMAKE_CURRENT_LIST_DIR}/pk_paint_codec.cpp ${CMAKE_CURRENT_LIST_DIR}/nanosvg_impl.cpp)
    target_link_libraries(pk_arrange_check PRIVATE libslic3r iconv)
    target_include_directories(pk_arrange_check PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../src ${CMAKE_BINARY_DIR}/src)
endif ()
