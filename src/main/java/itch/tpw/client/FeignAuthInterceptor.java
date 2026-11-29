package itch.tpw.client;

import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import feign.RequestInterceptor;
import feign.RequestTemplate;

// Reenvia el header Authorization que llego a ms-eventos a los servicios que se llaman por Feign
@Component
public class FeignAuthInterceptor implements RequestInterceptor {

	@Override
	public void apply(RequestTemplate template) {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
			String authorization = attrs.getRequest().getHeader("Authorization");
			if (authorization != null) {
				template.header("Authorization", authorization);
			}
		}
	}
}
