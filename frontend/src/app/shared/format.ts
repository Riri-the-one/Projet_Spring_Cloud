interface HttpProblem {
  status?: number;
  error?: { message?: string; detail?: string } | null;
}

/** Message lisible à partir d'une réponse `application/problem+json` du backend. */
export function httpMessage(problem: HttpProblem): string {
  const detail = problem.error?.detail ?? problem.error?.message;
  switch (problem.status) {
    case 0:
      return 'Serveur injoignable (gateway arrêtée ?).';
    case 400:
      return detail ?? 'Requête invalide (champ manquant ou date passée ?).';
    case 401:
      return 'Session expirée : reconnectez-vous.';
    case 403:
      return "Action refusée : vous n'avez pas le droit de faire cela.";
    case 404:
      return 'Introuvable.';
    case 409:
      return detail ?? 'Conflit (plus assez de places ?).';
    case 503:
      return 'Service temporairement indisponible, réessayez dans quelques secondes.';
    default:
      return detail ?? `Erreur ${problem.status ?? ''}`.trim();
  }
}
