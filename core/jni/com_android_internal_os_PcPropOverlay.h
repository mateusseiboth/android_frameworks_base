/*
 * Copyright (C) 2026 The LineageOS for PCs Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#pragma once

namespace android {

// Mobile mode (docs/pc-mobile-mode.md): gives the calling process, and the children it execs, its
// own view of the system properties, with the values of the chosen device profile. Must run in a
// zygote child that is still root and already in its own mount namespace. Returns false, and leaves
// the properties untouched, when anything fails or there is nothing to override.
bool ApplyPcPropOverlay(int user_id);

}  // namespace android
