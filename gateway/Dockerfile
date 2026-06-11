FROM nginx:1.27-alpine

# Eliminamos la config por defecto y colocamos la nuestra
RUN rm /etc/nginx/conf.d/default.conf
COPY nginx.conf /etc/nginx/conf.d/gateway.conf

EXPOSE 80

CMD ["nginx", "-g", "daemon off;"]
