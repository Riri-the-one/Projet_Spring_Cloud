import { HttpInterceptorFn } from '@angular/common/http';

import { APP } from '../../app-config';

/** Les composants écrivent `/api/...` ; la requête part vers la gateway, seul point d'entrée de l'API. */
export const gatewayInterceptor: HttpInterceptorFn = (request, next) =>
  next(request.url.startsWith('/api/') ? request.clone({ url: APP.gateway + request.url }) : request);
