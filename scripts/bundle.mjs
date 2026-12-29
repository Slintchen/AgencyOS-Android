// The Android host owns the output and the platform save bridge, not the shared UI.
import { fileURLToPath } from 'node:url';
process.env.AGENCYOS_PLATFORM = 'android';
process.env.AGENCYOS_HOST_ROOT = fileURLToPath(new URL('../', import.meta.url));
await import('../../AgencyOS-Mobile/scripts/bundle.mjs');
