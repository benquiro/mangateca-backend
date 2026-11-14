// Sitio de documentación de la API (feature 026). Sin cookies ni recursos externos.
// Todo texto que viene de la URL o de index.json se inserta con textContent, nunca con innerHTML.
(function () {
  'use strict';

  // Las páginas en la raíz usan rutas relativas; 404.html declara la base absoluta antes de cargar este script.
  var BASE = window.SITE_BASE || './';

  function el(tag, text, attributes) {
    var node = document.createElement(tag);
    if (text !== undefined && text !== null) {
      node.textContent = text;
    }
    Object.keys(attributes || {}).forEach(function (name) {
      node.setAttribute(name, attributes[name]);
    });
    return node;
  }

  function loadIndex() {
    return fetch(BASE + 'index.json', { cache: 'no-cache' }).then(function (response) {
      if (!response.ok) {
        throw new Error('index.json: HTTP ' + response.status);
      }
      return response.json();
    });
  }

  function versionList(index) {
    var list = el('ul', null, { class: 'versions' });
    index.versions.forEach(function (entry) {
      var item = el('li');
      item.appendChild(el('span', entry.version, { class: 'id' }));
      item.appendChild(el('span', entry.publishedOn, { class: 'date' }));
      if (entry.version === index.current) {
        item.appendChild(el('span', 'vigente', { class: 'badge' }));
      }
      var links = el('span', null, { class: 'links' });
      links.appendChild(el('a', 'Ver', { href: BASE + 'version.html?v=' + encodeURIComponent(entry.version) }));
      links.appendChild(el('a', 'Descargar OpenAPI', {
        href: BASE + encodeURIComponent(entry.version) + '/openapi.json',
        download: 'mangateca-openapi-' + entry.version + '.json'
      }));
      links.appendChild(el('a', 'Cambios', { href: BASE + encodeURIComponent(entry.version) + '/changelog.html' }));
      item.appendChild(links);
      list.appendChild(item);
    });
    return list;
  }

  function renderVersions(container, index) {
    container.textContent = '';
    if (!index.versions || index.versions.length === 0) {
      container.appendChild(el('p', 'Todavía no hay versiones publicadas.', { class: 'notice' }));
      return;
    }
    container.appendChild(versionList(index));
  }

  function renderError(container) {
    container.textContent = '';
    container.appendChild(el('p', 'No se pudo cargar la lista de versiones. Inténtelo de nuevo más tarde.', { class: 'notice' }));
  }

  function showVersions(containerId) {
    var container = document.getElementById(containerId);
    return loadIndex().then(function (index) {
      renderVersions(container, index);
      return index;
    }, function () {
      renderError(container);
    });
  }

  function startViewer() {
    var params = new URLSearchParams(window.location.search);
    var requested = params.get('v');
    var viewer = document.getElementById('swagger-ui');
    var message = document.getElementById('message');
    var bar = document.getElementById('viewer-title');

    loadIndex().then(function (index) {
      if (!requested) {
        if (index.current) {
          window.location.replace('version.html?v=' + encodeURIComponent(index.current));
        } else {
          message.appendChild(el('p', 'Todavía no hay versiones publicadas.', { class: 'notice' }));
        }
        return;
      }
      var published = (index.versions || []).some(function (entry) {
        return entry.version === requested;
      });
      if (!published) {
        message.appendChild(el('h1', 'Versión no publicada'));
        message.appendChild(el('p', 'La versión ' + requested + ' no está publicada.', { class: 'notice' }));
        message.appendChild(el('h2', 'Versiones publicadas'));
        var list = el('div', null, { id: 'versions' });
        message.appendChild(list);
        renderVersions(list, index);
        return;
      }
      bar.textContent = 'Mangateca API ' + requested + (requested === index.current ? ' (vigente)' : '');
      document.title = 'Mangateca API ' + requested;
      document.getElementById('changelog-link').setAttribute('href', encodeURIComponent(requested) + '/changelog.html');
      var download = document.getElementById('download-link');
      download.setAttribute('href', encodeURIComponent(requested) + '/openapi.json');
      download.setAttribute('download', 'mangateca-openapi-' + requested + '.json');
      window.SwaggerUIBundle({
        url: encodeURIComponent(requested) + '/openapi.json',
        dom_id: '#swagger-ui',
        deepLinking: true,
        docExpansion: 'list',
        supportedSubmitMethods: [],
        tryItOutEnabled: false,
        presets: [window.SwaggerUIBundle.presets.apis],
        layout: 'BaseLayout'
      });
      viewer.hidden = false;
    }).catch(function () {
      renderError(message);
    });
  }

  window.MangatecaSite = { showVersions: showVersions, startViewer: startViewer };
})();
