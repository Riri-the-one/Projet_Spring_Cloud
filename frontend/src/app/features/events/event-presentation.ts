export function categoryLabel(category: string | null | undefined): string {
  switch (category) {
    case 'CONCERT': return 'Concert';
    case 'CONFERENCE': return 'Conférence';
    case 'FESTIVAL': return 'Festival';
    case 'SPECTACLE': return 'Spectacle';
    case 'SPORT': return 'Sport';
    default: return 'Événement';
  }
}
