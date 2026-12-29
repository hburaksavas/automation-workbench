import type { JsonObject } from './mcpClient';

// Wording follows change_flow.py, which writes the same report on the command line.
const REASONS: Record<string, string> = {
    'timeout': 'Koşum zaman aşımına uğradı; test sonuçları kullanılmadı.',
    'build-or-test-failure': 'Derleme veya test başarısız oldu ya da seçilen bir senaryonun sonucu yok.',
    'no-scenario': 'Değişikliği sınayacak hiçbir TestTR senaryosu yok.',
    'coverage-gap': 'Etkilenen bazı sayfa veya route\'ların senaryosu yok.'
};
const OUTCOMES: Record<string, string> = { 'passed': 'Geçti', 'failed': 'Başarısız', 'unstable': 'Kararsız: yeniden denemede geçti', 'not-run': 'Sonuç yok' };
const STEPS: Record<string, string> = {
    'add-registry-page': 'Önce sayfayı Registry\'ye ekle.',
    'add-registry-objects': 'Önce sayfanın objelerini React taraması veya Discovery ile bul.',
    'add-requirement': 'Senaryosu olmayan onaylı gereksinim yok. Bu sayfa için bir gereksinim yaz ve onayla.',
    'draft-ready': 'Registry hazır. Aşağıdaki gereksinimlerden biri bu sayfayı anlatıyorsa taslak üretilebilir.'
};
const block = (value: string) => value.trim().split(/\r?\n/).map(line => '    ' + line).join('\n');

export function changeSummary(report: JsonObject): string {
    return `Değişiklik ${report.status === 'verified' ? 'doğrulandı' : 'inceleme gerektiriyor'}: ${report.scenarios.length} senaryo, ${report.coverageGaps.length} kapsam boşluğu.`;
}
export function changeReport(report: JsonObject, log: string): string {
    const fallback = report.fallbackReasons as string[];
    const parts = ['# Değişiklik koşum raporu', 'Sonuç: ' + (report.status === 'verified' ? 'doğrulandı' : 'inceleme gerekiyor'),
        ...report.reasons.map((reason: string) => '- ' + (REASONS[reason] ?? reason)),
        `Temel revizyon: ${report.baseRevision}. Değişen dosya: ${report.changedFiles.length}.`];
    if (fallback.length) parts.push('## Bütün senaryoların seçilme nedeni', block(fallback.join('\n')));
    parts.push('## Senaryolar');
    if (!report.scenarios.length) parts.push('Senaryo çalıştırılmadı.');
    for (const row of report.scenarios as JsonObject[]) {
        const reasons = (row.reasons as string[]).filter(reason => !fallback.includes(reason));
        parts.push(`### ${OUTCOMES[row.outcome] ?? row.outcome}: ${row.name}`, block([row.source, row.location, row.evidenceCode, ...reasons].filter(Boolean).join('\n')));
    }
    if (report.coverageGaps.length) {
        parts.push('## Kapsam boşlukları');
        for (const gap of report.coverageGaps as JsonObject[])
            parts.push(`### ${gap.page ?? gap.route}`, block(gap.files.join('\n')), STEPS[gap.nextStep] ?? gap.nextStep);
        if (report.requirementsWithoutScenario.length) {
            parts.push('## Senaryosu olmayan onaylı gereksinimler', 'Gereksinim kataloğu sayfa bilgisi taşımaz; hangisinin boşluğu kapattığına sen karar ver.');
            for (const row of report.requirementsWithoutScenario as JsonObject[]) parts.push(`${row.id}, sürüm ${row.version}:`, block(row.text));
        }
    }
    parts.push('## Maven logu', block(log));
    return parts.join('\n\n') + '\n';
}
