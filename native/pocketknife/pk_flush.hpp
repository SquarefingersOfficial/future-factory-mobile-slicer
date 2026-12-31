#pragma once

namespace Slic3r { class DynamicPrintConfig; }

namespace pocketknife {

// Replaces flush_volumes_matrix (N * N per nozzle) with Orca's colour-based flush volumes for the config's filament_colour, and sizes
// flush_multiplier to the nozzle count (missing entries 1, as the CLI). No-op for one filament. See pk_flush.cpp.
void compute_flush_matrix(Slic3r::DynamicPrintConfig& config);

} // namespace pocketknife
