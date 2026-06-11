# Sirve el dashboard con Nginx estático
FROM nginx:1.27-alpine

# Copiamos el dashboard
COPY index.html /usr/share/nginx/html/index.html

EXPOSE 3000

# Sobrescribimos el puerto por defecto de nginx
RUN sed -i 's/listen\s*80;/listen 3000;/g' /etc/nginx/conf.d/default.conf

CMD ["nginx", "-g", "daemon off;"]
