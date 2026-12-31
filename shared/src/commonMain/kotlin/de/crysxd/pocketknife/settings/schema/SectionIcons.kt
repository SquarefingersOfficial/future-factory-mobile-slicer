package de.crysxd.pocketknife.settings.schema

/**
 * SVG path data (24 x 24 viewBox, stroke icons, 1.9 stroke, round caps) of the section menu icons
 * (copied from the design). The UIs draw the path as it is.
 */
internal object SectionIcons {
    val paths: Map<SectionIcon, String> = mapOf(
        SectionIcon.Bed to "M4 3h16v18H4zM4 7h16M10 7h4v3l-2 2-2-2zM7.5 17h9",
        SectionIcon.Extruder to "M12 2v3M7.5 5h9v6h-9zM9.5 11h5L13 14.5h-2zM5 19.5h7.5",
        SectionIcon.Motion to "M9.95 14.05v-10M6.95 7.05l3-3 3 3M9.95 14.05h10M16.95 11.05l3 3-3 3M9.95 14.05l-5.9 5.9M4.05 15.75v4.2h4.2",
        SectionIcon.Gcode to "M6 3h8l4 4v14H6zM13 3v5h5M10.5 12 8.5 14l2 2M13.5 12l2 2-2 2",
        SectionIcon.Filament to "M11 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM11 7.5a4.5 4.5 0 0 1 4.5 4.5M11 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4ZM11 3h11",
        SectionIcon.Cooling to "M7 3.5h10A3.5 3.5 0 0 1 20.5 7v10a3.5 3.5 0 0 1-3.5 3.5H7A3.5 3.5 0 0 1 3.5 17V7A3.5 3.5 0 0 1 7 3.5ZM12 5.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13ZM12.0 12.0C11.6 9.6 12.6 7.0 15.2 6.3M12.0 12.0C14.3 12.9 16.0 15.0 15.3 17.6M12.0 12.0C10.1 13.5 7.4 14.0 5.5 12.1M12 12h.01",
        SectionIcon.Notes to "M13 20H5V4h11v5M8 8h5M8 12h3M18.5 11l2 2-6 6h-2v-2z",
        SectionIcon.Quality to "M12 2v2M8.5 4h7v3h-7zM10.5 7h3L12 9.5zM4 13h16M4 16.5h16M4 20h16",
        SectionIcon.Strength to "M3 19.5V14.5c0-3.3 2.5-6 5.6-6 2 0 3.4 1 4.1 2.3l.8-2.8c-1.2-.4-1.8-1.8-1-2.9l1.3-1.6c.8-1 2.3-1.2 3.3-.4l1.4 1.1c.9.7 1.1 2 .5 2.9l-.8 1 1.3 6.4c.5 2.6-1.5 5-4.1 5ZM8 14.5c1.6 0 3 .8 3.8 2",
        SectionIcon.Speed to "M4.5 18a8.5 8.5 0 1 1 15 0M12 14.5l4-4.5M12 6.5v1.5M6.8 9l1.1.9M17.2 9l-1.1.9",
        SectionIcon.Support to "M3 4.5h18M12 20v-6M12 14 6.5 4.5M12 14l5.5-9.5M12 14V4.5M8 20h8",
        SectionIcon.Others to "M4 6h9M17 6h3M15 4v4M4 12h3M11 12h9M9 10v4M4 18h11M19 18h1M17 16v4",
    )
}
