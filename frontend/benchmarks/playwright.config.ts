import base from '../playwright.config';

// Run with: scripts/e2e.sh --config benchmarks
export default { ...base, testDir: '.', fullyParallel: false, workers: 1, reporter: 'list' };
